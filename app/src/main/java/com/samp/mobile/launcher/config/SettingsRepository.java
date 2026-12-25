package com.samp.mobile.launcher.config;

import android.content.Context;
import android.util.Log;

import com.samp.mobile.launcher.util.ConfigValidator;

import org.ini4j.Wini;

import java.io.File;
import java.io.IOException;

/**
 * Single thread-safe gateway for reading and writing SAMP/settings.ini.
 */
public final class SettingsRepository {

    public static final String INI_REL_PATH = "SAMP/settings.ini";
    private static final Object LOCK = new Object();

    private SettingsRepository() {}

    public interface IniReader<T> {
        T read(Wini wini);
    }

    public interface IniWriter {
        void write(Wini wini);
    }

    public static final class EngineSettings {
        public int preset = 2;
        public int res = 90;
        public int dd = 85;
        public int shadows = 2;
        public int carRef = 2;
        public int fx = 2;
        public int bri = 62;
        public int atmo = 2;
        public int boost = 55;

        public int sens = 50;
        public boolean invertY = false;
        public int steer = 1;
        public boolean vib = true;

        public int sfx = 80;
        public int music = 60;
        public boolean mute = false;

        public int fps = 60;
        public boolean autoAim = false;
    }

    public static final class GfxPreset {
        public final int preset, res, dd, shadows, carRef, fx, bri, atmo, boost;

        private GfxPreset(int preset, int res, int dd, int shadows, int carRef, int fx, int bri, int atmo, int boost) {
            this.preset = preset;
            this.res = res;
            this.dd = dd;
            this.shadows = shadows;
            this.carRef = carRef;
            this.fx = fx;
            this.bri = bri;
            this.atmo = atmo;
            this.boost = boost;
        }
    }

    public static GfxPreset getPreset(int preset) {
        if (preset == 0) return new GfxPreset(0, 60, 45, 0, 0, 0, 60, 0, 35);
        if (preset == 1) return new GfxPreset(1, 80, 65, 1, 1, 1, 60, 2, 45);
        if (preset == 3) return new GfxPreset(3, 100, 100, 2, 3, 3, 64, 1, 75);
        return new GfxPreset(2, 90, 85, 2, 2, 2, 62, 2, 55);
    }

    private static File getIniFile(Context context) {
        return new File(context.getExternalFilesDir(null), INI_REL_PATH);
    }

    public static <T> T read(Context context, IniReader<T> reader, T fallback) {
        if (context == null) return fallback;
        synchronized (LOCK) {
            ConfigValidator.validateConfigFiles(context);
            File file = getIniFile(context);
            if (!file.exists()) return fallback;
            try {
                Wini wini = new Wini(file);
                return reader.read(wini);
            } catch (Exception e) {
                Log.w(Config.TAG, "SettingsRepository: read failed", e);
                return fallback;
            }
        }
    }

    public static boolean update(Context context, IniWriter writer) {
        if (context == null) return false;
        synchronized (LOCK) {
            ConfigValidator.validateConfigFiles(context);
            File file = getIniFile(context);
            if (!file.exists()) return false;
            File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
            try {
                Wini wini = new Wini(file);
                writer.write(wini);
                wini.store(tmp);
                if (!tmp.renameTo(file)) {
                    if (file.exists() && !file.delete()) {
                        Log.w(Config.TAG, "SettingsRepository: could not delete old ini");
                    }
                    if (!tmp.renameTo(file)) {
                        //noinspection ResultOfMethodCallIgnored
                        tmp.delete();
                        Log.w(Config.TAG, "SettingsRepository: atomic rename failed");
                        return false;
                    }
                }
                return true;
            } catch (IOException e) {
                if (tmp.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
                Log.w(Config.TAG, "SettingsRepository: write failed", e);
                return false;
            }
        }
    }

    public static boolean put(Context context, String section, String key, Object value) {
        return update(context, wini -> wini.put(section, key, value));
    }

    public static GfxPreset applyGraphicsPreset(Context context, int preset) {
        final GfxPreset p = getPreset(preset);
        update(context, wini -> {
            wini.put("graphics", "preset", p.preset);
            wini.put("graphics", "resolution", p.res);
            wini.put("graphics", "draw_distance", p.dd);
            wini.put("graphics", "shadows", p.shadows);
            wini.put("graphics", "car_reflections", p.carRef);
            wini.put("graphics", "fx_quality", p.fx);
            wini.put("graphics", "brightness", p.bri);
            wini.put("graphics", "atmosphere", p.atmo);
            wini.put("graphics", "color_boost", p.boost);
        });
        return p;
    }

    public static EngineSettings loadEngineSettings(Context context) {
        final EngineSettings s = new EngineSettings();
        return read(context, wini -> {
            s.preset = getInt(wini, "graphics", "preset", s.preset);
            s.res = getInt(wini, "graphics", "resolution", s.res);
            s.dd = getInt(wini, "graphics", "draw_distance", s.dd);
            s.shadows = getInt(wini, "graphics", "shadows", s.shadows);
            s.carRef = getInt(wini, "graphics", "car_reflections", s.carRef);
            s.fx = getInt(wini, "graphics", "fx_quality", s.fx);
            s.bri = getInt(wini, "graphics", "brightness", s.bri);
            s.atmo = getInt(wini, "graphics", "atmosphere", s.atmo);
            s.boost = getInt(wini, "graphics", "color_boost", s.boost);

            s.sens = getInt(wini, "controls", "sensitivity", s.sens);
            s.invertY = getBool(wini, "controls", "invert_y", s.invertY);
            s.steer = getInt(wini, "controls", "steering", s.steer);
            s.vib = getBool(wini, "controls", "vibration", s.vib);

            s.sfx = getInt(wini, "audio", "sfx_volume", s.sfx);
            s.music = getInt(wini, "audio", "music_volume", s.music);
            s.mute = getBool(wini, "audio", "mute", s.mute);

            s.fps = getInt(wini, "gui", "FPSLimit", s.fps);
            s.autoAim = getBool(wini, "client", "autoaim", s.autoAim);
            return s;
        }, s);
    }

    public static boolean saveEngineSettings(Context context, EngineSettings s) {
        return update(context, wini -> {
            wini.put("graphics", "preset", s.preset);
            wini.put("graphics", "resolution", s.res);
            wini.put("graphics", "draw_distance", s.dd);
            wini.put("graphics", "shadows", s.shadows);
            wini.put("graphics", "car_reflections", s.carRef);
            wini.put("graphics", "fx_quality", s.fx);
            wini.put("graphics", "brightness", s.bri);
            wini.put("graphics", "atmosphere", s.atmo);
            wini.put("graphics", "color_boost", s.boost);

            wini.put("controls", "sensitivity", s.sens);
            wini.put("controls", "invert_y", s.invertY ? 1 : 0);
            wini.put("controls", "steering", s.steer);
            wini.put("controls", "vibration", s.vib ? 1 : 0);

            wini.put("audio", "sfx_volume", s.sfx);
            wini.put("audio", "music_volume", s.music);
            wini.put("audio", "mute", s.mute ? 1 : 0);

            wini.put("gui", "FPSLimit", s.fps);
            wini.put("client", "autoaim", s.autoAim ? 1 : 0);
        });
    }

    public static int getInt(Wini wini, String section, String key, int def) {
        try {
            String v = wini.get(section, key);
            if (v == null || v.trim().isEmpty()) return def;
            v = v.trim();
            if ("true".equalsIgnoreCase(v)) return 1;
            if ("false".equalsIgnoreCase(v)) return 0;
            return Integer.parseInt(v);
        } catch (Exception e) {
            return def;
        }
    }

    public static boolean getBool(Wini wini, String section, String key, boolean def) {
        try {
            String v = wini.get(section, key);
            if (v == null || v.trim().isEmpty()) return def;
            v = v.trim();
            return "1".equals(v) || "true".equalsIgnoreCase(v);
        } catch (Exception e) {
            return def;
        }
    }
}
