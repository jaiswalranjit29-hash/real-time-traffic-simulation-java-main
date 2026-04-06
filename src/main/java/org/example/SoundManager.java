package org.example;

import javax.sound.sampled.*;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Singleton SoundManager to handle background loops and one-shot sound effects.
 * Supports WAV files natively via Java AudioSystem.
 */
public class SoundManager {

    private static final SoundManager INSTANCE = new SoundManager();

    private final Map<String, Clip> clips = new ConcurrentHashMap<>();
    private final Map<String, Boolean> isLooping = new ConcurrentHashMap<>();
    
    private float manualVolume = 0.8f;      // 0.0 to 1.0 - user slider control
    private float vehicleMultiplier = 1.0f; // 0.0 to 1.0 - auto-scale based on vehicle count
    private boolean muted = false;

    private SoundManager() {}

    public static SoundManager getInstance() {
        return INSTANCE;
    }

    /**
     * Preloads or ensures a sound is ready.
     * Supports both WAV and MP3 (via SPI).
     */
    private Clip getOrLoadClip(String name) {
        if (clips.containsKey(name)) {
            return clips.get(name);
        }

        try {
            String path = "/sounds/" + name;
            InputStream is = getClass().getResourceAsStream(path);
            if (is == null) return null;

            // Use BufferedInputStream to support marking/resetting which some SPIs need
            java.io.InputStream bufferedIn = new java.io.BufferedInputStream(is);
            AudioInputStream baseStream = AudioSystem.getAudioInputStream(bufferedIn);
            AudioFormat baseFormat = baseStream.getFormat();

            // MP3s need to be converted to PCM for standard Clip playback
            AudioFormat targetFormat = new AudioFormat(
                    AudioFormat.Encoding.PCM_SIGNED,
                    baseFormat.getSampleRate(),
                    16,
                    baseFormat.getChannels(),
                    baseFormat.getChannels() * 2,
                    baseFormat.getSampleRate(),
                    false);

            AudioInputStream decodedStream = AudioSystem.getAudioInputStream(targetFormat, baseStream);
            
            Clip clip = AudioSystem.getClip();
            clip.open(decodedStream);
            
            clips.put(name, clip);
            return clip;
        } catch (Exception e) {
            Logging.LOG.warning("Could not load sound: " + name + " - " + e.getMessage());
            return null;
        }
    }

    /**
     * Plays a sound once. Useful for clicks/beeps.
     */
    public void playOneShot(String name) {
        if (muted) return;
        
        new Thread(() -> {
            try {
                Clip clip = getOrLoadClip(name);
                if (clip == null) return;

                if (clip.isRunning()) clip.stop();
                clip.setFramePosition(0);
                
                updateClipVolume(clip);
                clip.start();
            } catch (Exception e) {
                // ignore
            }
        }).start();
    }

    /**
     * Manages a looping background sound (Rain, Siren).
     * @param active if true, start looping; if false, stop.
     */
    public void setLoopActive(String name, boolean active) {
        if (active == Boolean.TRUE.equals(isLooping.get(name))) return;

        if (active) {
            isLooping.put(name, true);
            startLoop(name);
        } else {
            isLooping.put(name, false);
            stopLoop(name);
        }
    }

    private void startLoop(String name) {
        if (muted) return;
        
        try {
            Clip clip = getOrLoadClip(name);
            if (clip == null) return;

            updateClipVolume(clip);
            clip.setFramePosition(0);
            clip.loop(Clip.LOOP_CONTINUOUSLY);
        } catch (Exception e) {
            Logging.LOG.warning("Failed to start loop: " + name);
        }
    }

    private void stopLoop(String name) {
        Clip clip = clips.get(name);
        if (clip != null && clip.isRunning()) {
            clip.stop();
        }
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
        if (muted) {
            for (Clip c : clips.values()) {
                if (c.isRunning()) c.stop();
            }
        } else {
            // Restart current loops
            for (Map.Entry<String, Boolean> entry : isLooping.entrySet()) {
                if (entry.getValue()) startLoop(entry.getKey());
            }
        }
    }

    public boolean isMuted() { return muted; }

    public void setVolume(float volume) {
        this.manualVolume = Math.max(0f, Math.min(1f, volume));
        updateAllClipVolumes();
    }

    /**
     * Dynamically adjust volume multiplier based on active vehicle count.
     * More vehicles = louder background noise. Works as multiplier to manual volume.
     * @param activeVehicleCount number of active vehicles in simulation
     */
    public void updateAmbientVolumeByVehicleCount(int activeVehicleCount) {
        // Scale vehicle count to multiplier: 0 vehicles = 0%, 50+ vehicles = 100% multiplier
        // Using logarithmic scale for smoother progression
        float multiplier;
        if (activeVehicleCount <= 0) {
            multiplier = 0.0f;
        } else if (activeVehicleCount >= 50) {
            multiplier = 1.0f; // Max multiplier
        } else {
            // Logarithmic scale: sqrt(count/50) for smooth ramp
            multiplier = (float) Math.sqrt(activeVehicleCount / 50.0);
        }
        this.vehicleMultiplier = multiplier;
        updateAllClipVolumes();
    }

    private void updateAllClipVolumes() {
        for (Clip c : clips.values()) {
            if (c != null) updateClipVolume(c);
        }
    }

    private void updateClipVolume(Clip clip) {
        if (clip == null) return;
        try {
            if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                FloatControl gainControl = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                // Combine manual volume + vehicle multiplier
                float finalVolume = manualVolume * vehicleMultiplier;
                // Convert 0.0-1.0 to decibels
                float dB = (float) (Math.log(finalVolume == 0 ? 0.0001 : finalVolume) / Math.log(10.0) * 20.0);
                gainControl.setValue(dB);
            }
        } catch (Exception ignored) {}
    }
}
