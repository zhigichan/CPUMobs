package com.zhigichan.cpumobs.mixin.entity;

import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Mixin(AttributeMap.class)
public abstract class AttributeMapMixin {

    @Shadow @Final @Mutable private Map<Attribute, AttributeInstance> attributes;
    @Shadow @Final @Mutable private Set<AttributeInstance> dirtyAttributes;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void cpumobs$makeThreadSafe(AttributeSupplier supplier, CallbackInfo ci) {
        this.attributes = new ConcurrentHashMap<>(this.attributes);
        this.dirtyAttributes = ConcurrentHashMap.newKeySet();
    }
}
