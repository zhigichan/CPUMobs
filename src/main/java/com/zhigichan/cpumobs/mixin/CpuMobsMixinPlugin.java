package com.zhigichan.cpumobs.mixin;

import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class CpuMobsMixinPlugin implements IMixinConfigPlugin {

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.contains(".compat.lithium.")) {
            return LoadingModList.get().getModFileById("lithium") != null;
        }
        if (mixinClassName.contains(".compat.sable.")) {
            return LoadingModList.get().getModFileById("sable") != null;
        }
        if (mixinClassName.contains(".compat.create.")) {
            return LoadingModList.get().getModFileById("create") != null;
        }
        if (mixinClassName.contains(".compat.barched.")) {
            var modFile = LoadingModList.get().getModFileById("barched");
            return modFile != null && modFile.versionString().startsWith("0.0.13");
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
