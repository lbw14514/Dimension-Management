package com.wuyulbw.dimensionmanagement.mixin;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class DimensionManagementMixinPlugin implements IMixinConfigPlugin {
    private static final String PACKAGE = "com.wuyulbw.dimensionmanagement.mixin.compat.";

    private static final Set<String> AE2 = Set.of("Ae2NetworkStorageMixin", "Ae2StorageServiceMixin");
    private static final Set<String> REFINED_STORAGE =
            Set.of("RefinedStorageComponentMixin", "RefinedStorageRootStorageMixin");
    private static final Set<String> PIPEZ = Set.of(
            "PipezConnectionMixin",
            "PipezEnergyPipeMixin",
            "PipezFluidPipeMixin",
            "PipezGasPipeMixin",
            "PipezItemPipeMixin"
    );
    private static final Set<String> LOOTR = Set.of("LootrInventoryMixin");
    private static final Set<String> MEKANISM = Set.of("MekanismQuantumEntangloporterMixin");

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!mixinClassName.startsWith(PACKAGE)) {
            return true;
        }
        String simpleName = mixinClassName.substring(PACKAGE.length());
        if (AE2.contains(simpleName)) {
            return compatible("ae2", "26.1");
        }
        if (REFINED_STORAGE.contains(simpleName)) {
            return compatible("refinedstorage", "3.2");
        }
        if (PIPEZ.contains(simpleName)) {
            return compatible("pipez", "1.2.31");
        }
        if (LOOTR.contains(simpleName)) {
            return compatible("lootr", "1.23.38");
        }
        if (MEKANISM.contains(simpleName)) {
            return compatible("mekanism", "10.8");
        }
        return true;
    }

    private static boolean compatible(String modId, String versionPrefix) {
        FMLLoader loader = FMLLoader.getCurrentOrNull();
        LoadingModList list = loader == null ? null : loader.getLoadingModList();
        if (list == null) {
            return false;
        }
        var mod = list.getModFileById(modId);
        // 目标方法变了宁可跳过兼容层，也不要让服务器启动崩
        return mod != null && mod.versionString().startsWith(versionPrefix);
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(
            String targetClassName,
            ClassNode targetClass,
            String mixinClassName,
            IMixinInfo mixinInfo
    ) {
    }

    @Override
    public void postApply(
            String targetClassName,
            ClassNode targetClass,
            String mixinClassName,
            IMixinInfo mixinInfo
    ) {
    }
}
