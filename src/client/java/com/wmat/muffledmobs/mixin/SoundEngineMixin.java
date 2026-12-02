package com.wmat.muffledmobs.mixin;

import java.util.Map;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.wmat.muffledmobs.LowPass;
import com.wmat.muffledmobs.Muffler;

import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;

/**
 * All sound hooks (Fabric API has no sound events):
 * <ul>
 * <li>start of {@code play} (NeoForge's PlaySoundEvent): judge the sound, cancel it if it is silenced;</li>
 * <li>channel handle created in {@code play} (NeoForge's PlaySoundSourceEvent / PlayStreamingSourceEvent): put the
 * low-pass filter on the new OpenAL source, on the sound thread;</li>
 * <li>{@code loadLibrary} (NeoForge's SoundEngineLoadEvent): the OpenAL context was recreated;</li>
 * <li>the volume multiplier both when a sound starts and every time a ticking sound's volume updates.</li>
 * </ul>
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
    @Shadow @Final private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;

    /**
     * Right before {@code sound.canPlaySound()}, i.e. after the engine-loaded check. On NeoForge (Connector) this is
     * also after NeoForge's own PlaySoundEvent hook, and {@code sound} is the instance that hook left in place.
     */
    @Inject(method = "play",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/sounds/SoundInstance;canPlaySound()Z"),
            cancellable = true)
    private void muffledmobs$onPlay(SoundInstance sound, CallbackInfo ci) {
        if (sound != null && !Muffler.onPlay(sound)) ci.cancel();
    }

    /**
     * The channel for the new sound has just been created. The filter is a source property, so setting it in the
     * first task queued for the channel (before the buffer is attached and the source played) has the same effect
     * as NeoForge's after-play source events.
     */
    @ModifyExpressionValue(method = "play",
            at = @At(value = "INVOKE", target = "Ljava/util/concurrent/CompletableFuture;join()Ljava/lang/Object;"))
    private Object muffledmobs$onChannel(Object handle, @Local(argsOnly = true) SoundInstance sound) {
        if (handle instanceof ChannelAccess.ChannelHandle h && Muffler.isJudged(sound)) {
            h.execute(ch -> LowPass.apply(sound, ch));
        }
        return handle;
    }

    @Inject(method = "loadLibrary",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/sounds/SoundEngine;loaded:Z",
                    opcode = org.objectweb.asm.Opcodes.PUTFIELD, shift = At.Shift.AFTER))
    private void muffledmobs$onLoaded(CallbackInfo ci) {
        LowPass.invalidate();
    }

    @ModifyReturnValue(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F", at = @At("RETURN"))
    private float muffledmobs$tickVolume(float volume, SoundInstance sound) {
        float hfBefore = Muffler.highFreq(sound);
        float result = muffledmobs$scale(volume, sound);
        float hfAfter = Muffler.highFreq(sound);
        if (Math.abs(hfAfter - hfBefore) > 0.01f) {
            // A looping sound moved into/out of cover: update its low-pass filter on the sound thread.
            ChannelAccess.ChannelHandle handle = this.instanceToChannel.get(sound);
            if (handle != null) handle.execute(ch -> LowPass.apply(sound, ch));
        }
        return result;
    }

    @ModifyExpressionValue(method = "play",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"))
    private float muffledmobs$startVolume(float volume, @Local(argsOnly = true) SoundInstance sound) {
        return muffledmobs$scale(volume, sound);
    }

    private static float muffledmobs$scale(float volume, SoundInstance sound) {
        float scaled = volume * Muffler.volumeFactor(sound);
        // Vanilla skips or stops looping sounds whose volume is exactly 0; keep silenced loops alive (inaudibly)
        // so they can come back when you leave the room. A real 0 from the volume sliders is left untouched.
        if (volume > 0f && sound instanceof TickableSoundInstance) return Math.max(scaled, Muffler.TICKABLE_FLOOR);
        return scaled;
    }
}
