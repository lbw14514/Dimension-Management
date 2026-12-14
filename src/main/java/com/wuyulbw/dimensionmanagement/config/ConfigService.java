package com.wuyulbw.dimensionmanagement.config;

import com.wuyulbw.dimensionmanagement.runtime.RuntimeProfileService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ConfigService {
    private static final Logger LOGGER = LoggerFactory.getLogger(ConfigService.class);

    private final Path configDir;
    private volatile DimensionConfigLoader.LoadResult result;
    private volatile boolean safeMode;
    private volatile boolean hasSuccessfulLoad;

    public ConfigService() {
        this(ConfigPaths.defaultConfigDir());
    }

    public ConfigService(Path configDir) {
        this.configDir = configDir.toAbsolutePath().normalize();
        applyInitial(loadInitial());
    }

    public Path configDir() {
        return configDir;
    }

    public DimensionConfigLoader.LoadResult result() {
        return result;
    }

    public boolean isSafeMode() {
        return safeMode;
    }

    public int playerScanExemptPermissionLevel() {
        return result.scanExemptPermissionLevel();
    }

    // 只有成功加载过且不在安全模式时才允许生成数据包，避免空配置删掉已有维度
    public boolean canGenerateDatapack() {
        return hasSuccessfulLoad && !safeMode;
    }

    public void enterSafeMode(String reason) {
        safeMode = true;
        RuntimeProfileService.setSafeMode(true);
        LOGGER.error("维度配置进入安全模式: {}", reason);
    }

    public List<String> validateKnownContentIds(MinecraftServer server) {
        List<String> errors = new ArrayList<>();
        Map<String, Set<Identifier>> known = new HashMap<>();
        var registries = server.registryAccess();
        known.put("blocks", new HashSet<>(registries.lookupOrThrow(Registries.BLOCK).keySet()));
        known.put("items", new HashSet<>(registries.lookupOrThrow(Registries.ITEM).keySet()));
        known.put("entities", new HashSet<>(registries.lookupOrThrow(Registries.ENTITY_TYPE).keySet()));
        known.put("biomes", new HashSet<>(registries.lookupOrThrow(Registries.BIOME).keySet()));
        known.put("structures", new HashSet<>(registries.lookupOrThrow(Registries.STRUCTURE).keySet()));

        Set<Identifier> features = new HashSet<>(
                registries.lookupOrThrow(Registries.CONFIGURED_FEATURE).keySet()
        );
        features.addAll(registries.lookupOrThrow(Registries.PLACED_FEATURE).keySet());
        known.put("features", features);

        ResourceManager resources = server.getResourceManager();
        Set<Identifier> recipes = resourceIds(resources, "recipe");
        recipes.addAll(resourceIds(resources, "recipes"));
        known.put("recipes", recipes);

        Set<Identifier> loot = resourceIds(resources, "loot_table");
        loot.addAll(resourceIds(resources, "loot_tables"));
        known.put("loot", loot);

        for (DimensionConfig config : result.dimensions().values()) {
            for (Map.Entry<String, ContentPolicy.CategoryPolicy> category : config.content().categories().entrySet()) {
                Set<Identifier> ids = known.get(category.getKey());
                if (ids == null) {
                    continue;
                }
                List<String> configured = new ArrayList<>();
                configured.addAll(category.getValue().allow());
                configured.addAll(category.getValue().deny());
                for (String id : configured) {
                    if (id.endsWith(":*")) {
                        continue;
                    }
                    Identifier key = Identifier.tryParse(id);
                    if (key == null || !ids.contains(key)) {
                        errors.add(config.id() + ": 未知 " + category.getKey() + " 条目 " + id);
                    }
                }
            }
        }
        return errors;
    }

    private static Set<Identifier> resourceIds(ResourceManager manager, String folder) {
        Set<Identifier> ids = new HashSet<>();
        String prefix = folder + "/";
        for (Identifier resource : manager.listResources(
                folder,
                path -> path.getPath().endsWith(".json")
        ).keySet()) {
            String path = resource.getPath();
            if (path.startsWith(prefix)) {
                path = path.substring(prefix.length());
            }
            if (path.endsWith(".json")) {
                path = path.substring(0, path.length() - 5);
            }
            Identifier id = Identifier.tryParse(resource.getNamespace() + ":" + path);
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    public DimensionConfigLoader.LoadResult validate() {
        Path profile = ConfigPaths.runtimeProfileFile(configDir);
        if (Files.isRegularFile(profile)) {
            return RuntimeProfileLoader.load(profile);
        }
        return new DimensionConfigLoader(configDir).load();
    }

    public DimensionConfigLoader.LoadResult reload() {
        Path profile = ConfigPaths.runtimeProfileFile(configDir);
        if (Files.isRegularFile(profile)) {
            return reloadProfile(profile);
        }
        return applyReload(new DimensionConfigLoader(configDir).load());
    }

    public DimensionConfigLoader.LoadResult reload(MinecraftServer server) {
        Path profile = ConfigPaths.runtimeProfileFile(configDir);
        try {
            if (Files.isRegularFile(profile)) {
                RuntimeProfileWriter.refreshServer(profile, server);
            } else {
                DimensionConfigLoader.LoadResult legacy = new DimensionConfigLoader(configDir).load();
                if (legacy.hasErrors()) {
                    // 有错误时不导出单文件 半成品会丢掉解析失败的旧维度
                    LOGGER.warn("旧配置迁移有错误 跳过单文件导出以保留旧维度");
                    return applyFailure(legacy);
                }
                String invalidSource = firstInvalidSource(legacy);
                if (invalidSource != null) {
                    // 旧加载器不校验 source 先拦住 避免写出单文件后立刻又进安全模式
                    return applyFailure(new DimensionConfigLoader.LoadResult(
                            configDir,
                            Map.of(),
                            List.of(invalidSource)
                    ));
                }
                RuntimeProfileWriter.export(configDir, legacy, server);
                LOGGER.info("已生成运行时维度配置 {}", profile);
            }
        } catch (IOException exception) {
            return applyFailure(new DimensionConfigLoader.LoadResult(
                    configDir,
                    Map.of(),
                    List.of("生成运行时配置失败: " + exception.getMessage())
            ));
        }
        return reloadProfile(profile);
    }

    public Path exportProfile(MinecraftServer server) throws IOException {
        Path profile = ConfigPaths.runtimeProfileFile(configDir);
        if (Files.isRegularFile(profile)) {
            RuntimeProfileWriter.refreshServer(profile, server);
            return profile;
        }
        DimensionConfigLoader.LoadResult legacy = new DimensionConfigLoader(configDir).load();
        if (legacy.hasErrors()) {
            // 手动导出同样不能写出残缺单文件 否则会覆盖旧维度
            throw new IOException("旧配置有 " + legacy.errors().size()
                    + " 个错误 拒绝生成残缺单文件: " + legacy.errors().get(0));
        }
        String invalidSource = firstInvalidSource(legacy);
        if (invalidSource != null) {
            throw new IOException("旧配置有非法 source 拒绝生成残缺单文件: " + invalidSource);
        }
        return RuntimeProfileWriter.export(configDir, legacy, server);
    }

    private DimensionConfigLoader.LoadResult loadInitial() {
        Path profile = ConfigPaths.runtimeProfileFile(configDir);
        if (Files.isRegularFile(profile)) {
            return RuntimeProfileLoader.load(profile);
        }
        return new DimensionConfigLoader(configDir).load();
    }

    private DimensionConfigLoader.LoadResult reloadProfile(Path profile) {
        return applyReload(RuntimeProfileLoader.load(profile));
    }

    private DimensionConfigLoader.LoadResult applyReload(DimensionConfigLoader.LoadResult loaded) {
        if (loaded.hasErrors()) {
            // 加载失败不替换当前配置 避免半成品生效
            safeMode = true;
            RuntimeProfileService.setSafeMode(true);
            logErrors("维度配置重载失败", loaded);
            if (hasSuccessfulLoad) {
                LOGGER.warn("维度配置重载失败 保留上一份成功配置 共 {} 个维度", result.dimensions().size());
            } else {
                result = emptyResult(loaded);
            }
            RuntimeProfileService.apply(result);
            LOGGER.warn("维度配置进入安全模式 内容策略默认拒绝");
            return loaded;
        }
        result = loaded;
        safeMode = false;
        RuntimeProfileService.setSafeMode(false);
        hasSuccessfulLoad = true;
        RuntimeProfileService.apply(result);
        LOGGER.info("维度配置加载完成 共 {} 个维度", loaded.dimensions().size());
        return loaded;
    }

    private DimensionConfigLoader.LoadResult applyFailure(DimensionConfigLoader.LoadResult loaded) {
        safeMode = true;
        RuntimeProfileService.setSafeMode(true);
        logErrors("维度配置生成失败", loaded);
        if (!hasSuccessfulLoad) {
            result = emptyResult(loaded);
        }
        RuntimeProfileService.apply(result);
        LOGGER.warn("维度配置进入安全模式 内容策略默认拒绝");
        return loaded;
    }

    private void applyInitial(DimensionConfigLoader.LoadResult loaded) {
        if (loaded.hasErrors()) {
            result = emptyResult(loaded);
            safeMode = true;
            RuntimeProfileService.setSafeMode(true);
            hasSuccessfulLoad = false;
            logErrors("维度配置首次加载失败", loaded);
            LOGGER.warn("维度配置进入安全模式 未信任半成品配置 内容策略默认拒绝");
            RuntimeProfileService.apply(result);
            return;
        }
        result = loaded;
        safeMode = false;
        RuntimeProfileService.setSafeMode(false);
        hasSuccessfulLoad = true;
        RuntimeProfileService.apply(result);
        LOGGER.info("维度配置加载完成 共 {} 个维度", loaded.dimensions().size());
    }

    private static DimensionConfigLoader.LoadResult emptyResult(DimensionConfigLoader.LoadResult loaded) {
        return new DimensionConfigLoader.LoadResult(loaded.configDir(), Map.of(), loaded.errors());
    }

    private static String firstInvalidSource(DimensionConfigLoader.LoadResult loaded) {
        for (DimensionConfig config : loaded.dimensions().values()) {
            String source = config.source();
            if (!"managed".equals(source) && !"existing".equals(source)) {
                return config.id() + ": source 只能是 managed 或 existing 实际为 " + source;
            }
        }
        return null;
    }

    private static void logErrors(String prefix, DimensionConfigLoader.LoadResult loaded) {
        LOGGER.warn("{} 共 {} 个错误", prefix, loaded.errors().size());
        for (String error : loaded.errors()) {
            LOGGER.warn("配置错误: {}", error);
        }
    }
}
