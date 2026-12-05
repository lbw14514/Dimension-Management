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
            return loaded("ae2");
        }
        if (REFINED_STORAGE.contains(simpleName)) {
            return loaded("refinedstorage");
        }
        if (PIPEZ.contains(simpleName)) {
            return loaded("pipez");
        }
        if (LOOTR.contains(simpleName)) {
            return loaded("lootr");
        }
        if (MEKANISM.contains(simpleName)) {
            return loaded("mekanism");
        }
        return true;
    }

    private static boolean loaded(String modId) {
        FMLLoader loader = FMLLoader.getCurrentOrNull();
        LoadingModList list = loader == null ? null : loader.getLoadingModList();
        return list != null && list.getModFileById(modId) != null;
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
