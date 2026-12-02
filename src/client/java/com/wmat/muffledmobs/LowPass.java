package com.wmat.muffledmobs;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;
import org.slf4j.Logger;

import com.mojang.blaze3d.audio.Channel;
import com.mojang.logging.LogUtils;
import com.wmat.muffledmobs.mixin.ChannelAccessor;

import net.minecraft.client.resources.sounds.SoundInstance;

/** OpenAL EFX low-pass "through the wall" filter. Only ever called on the sound engine thread. */
public final class LowPass {
    private static final Logger LOGGER = LogUtils.getLogger();

    private LowPass() {}

    private static volatile boolean invalidated = true;
    private static boolean supported;
    private static int filter;

    /** Sound engine (re)loaded: the old OpenAL context and filter are gone. */
    public static void invalidate() {
        invalidated = true;
    }

    private static boolean ensure() {
        if (invalidated) {
            invalidated = false;
            filter = 0;
            supported = false;
            try {
                long ctx = ALC10.alcGetCurrentContext();
                long device = ctx == 0 ? 0 : ALC10.alcGetContextsDevice(ctx);
                if (device != 0 && ALC10.alcIsExtensionPresent(device, "ALC_EXT_EFX")) {
                    AL10.alGetError();
                    int f = EXTEfx.alGenFilters();
                    EXTEfx.alFilteri(f, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
                    if (AL10.alGetError() == AL10.AL_NO_ERROR) {
                        filter = f;
                        supported = true;
                    } else {
                        LOGGER.warn("[Muffled Mobs] OpenAL low-pass filter unavailable; muffling will only lower volume.");
                    }
                } else {
                    LOGGER.warn("[Muffled Mobs] OpenAL EFX not supported; muffling will only lower volume.");
                }
            } catch (Throwable t) {
                LOGGER.warn("[Muffled Mobs] Could not set up low-pass filter", t);
            }
        }
        return supported;
    }

    /** A source just started playing this sound. */
    public static void apply(SoundInstance sound, Channel channel) {
        if (!MuffleConfig.ready() || !MuffleConfig.get().lowPassEnabled()) return;
        if (!Muffler.isJudged(sound)) return; // never touch sounds that aren't ours
        if (!ensure()) return;
        int source = ((ChannelAccessor) channel).muffledmobs$getSource();
        float hf = Muffler.highFreq(sound);
        try {
            if (hf < 0.999f) {
                EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, 1.0f);
                EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, Math.max(0f, Math.min(1f, hf)));
                AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, filter);
            } else {
                // Only reached for our own (re-judged, now clear) sounds: remove our filter.
                AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
            }
            AL10.alGetError();
        } catch (Throwable t) {
            LOGGER.warn("[Muffled Mobs] Low-pass filter failed, disabling it", t);
            supported = false;
        }
    }
}
