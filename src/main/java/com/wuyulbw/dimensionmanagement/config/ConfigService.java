package com.wuyulbw.dimensionmanagement.config;

import com.wuyulbw.dimensionmanagement.runtime.RuntimeProfileService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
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

    public void enterSafeMode(String reason) {
        safeMode = true;
        LOGGER.error("维度配置进入安全模式: {}", reason);
    }

    public List<String> validateKnownContentIds(RegistryAccess registryAccess) {
        List<String> errors = new ArrayList<>();
        Map<String, Registry<?>> registries = new HashMap<>();
        registries.put("blocks", registryAccess.lookupOrThrow(Registries.BLOCK));
        registries.put("items", registryAccess.lookupOrThrow(Registries.ITEM));
        registries.put("entities", registryAccess.lookupOrThrow(Registries.ENTITY_TYPE));
        // 坑：只校验 blocks/items/entities，biomes/recipes/structures/loot/features 不校验存在性。

        for (DimensionConfig config : result.dimensions().values()) {
            for (Map.Entry<String, ContentPolicy.CategoryPolicy> category : config.content().categories().entrySet()) {
                Registry<?> registry = registries.get(category.getKey());
                if (registry == null) {
                    continue;
                }
                List<String> ids = new ArrayList<>();
                ids.addAll(category.getValue().allow());
                ids.addAll(category.getValue().deny());
                for (String id : ids) {
                    if (id.startsWith("#") || id.endsWith(":*")) {
                        continue;
                    }
                    Identifier key = Identifier.tryParse(id);
                    if (key == null || !registry.containsKey(key)) {
                        errors.add(config.id() + ": 未知 " + category.getKey() + " 条目 " + id);
                    }
                }
            }
        }
        return errors;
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
                    logErrors("旧配置迁移有错误", legacy);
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
        hasSuccessfulLoad = true;
        RuntimeProfileService.apply(result);
        LOGGER.info("维度配置加载完成 共 {} 个维度", loaded.dimensions().size());
        return loaded;
    }

    private DimensionConfigLoader.LoadResult applyFailure(DimensionConfigLoader.LoadResult loaded) {
        safeMode = true;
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
            hasSuccessfulLoad = false;
            logErrors("维度配置首次加载失败", loaded);
            LOGGER.warn("维度配置进入安全模式 未信任半成品配置 内容策略默认拒绝");
            RuntimeProfileService.apply(result);
            return;
        }
        result = loaded;
        safeMode = false;
        hasSuccessfulLoad = true;
        RuntimeProfileService.apply(result);
        LOGGER.info("维度配置加载完成 共 {} 个维度", loaded.dimensions().size());
    }

    private static DimensionConfigLoader.LoadResult emptyResult(DimensionConfigLoader.LoadResult loaded) {
        return new DimensionConfigLoader.LoadResult(loaded.configDir(), Map.of(), loaded.errors());
    }

    private static void logErrors(String prefix, DimensionConfigLoader.LoadResult loaded) {
        LOGGER.warn("{} 共 {} 个错误", prefix, loaded.errors().size());
        for (String error : loaded.errors()) {
            LOGGER.warn("配置错误: {}", error);
        }
    }
}
