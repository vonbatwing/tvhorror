package com.tvhorror.client;

import com.tvhorror.TvHorror;
import com.tvhorror.block.TvBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * One WaterMedia video player per TV. Client only.
 *
 * WaterMedia is looked up at runtime (reflection), so:
 *  - the mod compiles and loads without WaterMedia installed (TVs then show static),
 *  - it adapts to WaterMedia 3.x (PlayerAPI / MRL / MediaPlayer) and 2.1.x (videolan.VideoPlayer),
 *  - a renamed method in a future WaterMedia update means static instead of a crash.
 */
public final class TvVideoManager {
    private static final Logger LOG = LoggerFactory.getLogger("tvhorror/video");
    private static final Map<BlockPos, Screen> SCREENS = new HashMap<>();
    private static final double MAX_DISTANCE_SQ = 64 * 64;
    private static Boolean available;

    private TvVideoManager() {}

    /** True if WaterMedia is installed. */
    public static boolean available() {
        if (available == null) {
            available = ModList.get().isLoaded("watermedia");
            if (!available) LOG.warn("WaterMedia isn't installed: TVs will show static instead of videos.");
        }
        return available;
    }

    /** GL texture id for this TV's current video, or 0 while loading / unavailable (caller shows static). */
    public static int textureFor(BlockPos pos, String source) {
        if (!available()) return 0;
        Screen screen = SCREENS.get(pos);
        if (screen == null || !screen.source.equals(source)) {
            if (screen != null) screen.release();
            screen = new Screen(source);
            SCREENS.put(pos.immutable(), screen);
            screen.open();
        }
        return screen.texture();
    }

    /** Every client tick: stop players whose TV was switched off, removed, or is far away. */
    public static void tick() {
        if (SCREENS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null || mc.player == null) {
            releaseAll();
            return;
        }
        Iterator<Map.Entry<BlockPos, Screen>> it = SCREENS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, Screen> e = it.next();
            String wanted = level.getBlockEntity(e.getKey()) instanceof TvBlockEntity tv ? tv.clientSource() : null;
            boolean far = mc.player.blockPosition().distSqr(e.getKey()) > MAX_DISTANCE_SQ;
            if (wanted == null || far || !wanted.equals(e.getValue().source)) {
                e.getValue().release();
                it.remove();
            }
        }
    }

    public static void releaseAll() {
        SCREENS.values().forEach(Screen::release);
        SCREENS.clear();
    }

    // ------------------------------------------------------------------ one TV's player
    private static final class Screen {
        final String source;
        Object mrl;        // WaterMedia 3: resolved media location
        Object player;     // WaterMedia 3 MediaPlayer, or WaterMedia 2.1 VideoPlayer
        boolean started;
        boolean failed;

        Screen(String source) { this.source = source; }

        void open() {
            if (source.isEmpty()) { failed = true; return; }       // no video set: static
            try {
                URI uri = resolve(source);
                Class<?> playerApi = tryClass("org.watermedia.api.player.PlayerAPI");
                Method mrlMethod = playerApi == null ? null : find(playerApi, "mrl", 1);
                if (mrlMethod != null) {
                    // WaterMedia 3.x: PlayerAPI.mrl(uri) resolves the link in the background.
                    Object arg = mrlMethod.getParameterTypes()[0] == String.class ? uri.toString() : uri;
                    mrl = mrlMethod.invoke(null, arg);
                    return;
                }
                // WaterMedia 2.1.x: new VideoPlayer(Executor) + start(URI)
                Class<?> vp = tryClass("org.watermedia.api.player.videolan.VideoPlayer");
                if (vp == null) throw new IllegalStateException("No supported WaterMedia player API found");
                Constructor<?> ctor = vp.getConstructor(Executor.class);
                player = ctor.newInstance(Minecraft.getInstance());
                Method start = find(vp, "start", 1);
                start.invoke(player, uri);
                started = true;
            } catch (Throwable t) {
                fail("Couldn't open " + source, t);
            }
        }

        int texture() {
            if (failed) return 0;
            try {
                if (player == null) {
                    if (mrl == null || !isLoaded(mrl)) return 0;        // still resolving
                    player = createPlayer(mrl, Thread.currentThread());
                }
                if (!started) {
                    started = true;
                    Method start = first(player.getClass(), new String[]{"start", "play", "resume"});
                    if (start != null) start.invoke(player);
                }
                Method tex = first(player.getClass(), new String[]{"texture", "getTexture", "textureId"});
                if (tex == null) throw new IllegalStateException("No texture() method on " + player.getClass());
                Object id = tex.invoke(player);
                return id instanceof Number n ? (int) n.longValue() : 0;
            } catch (Throwable t) {
                fail("Playback failed for " + source, t);
                return 0;
            }
        }

        void release() {
            if (player != null) {
                try {
                    Method m = first(player.getClass(), new String[]{"release", "stop", "close"});
                    if (m != null) m.invoke(player);
                } catch (Throwable t) {
                    LOG.warn("Couldn't release the player for {}", source, t);
                }
            }
            player = null;
        }

        private void fail(String msg, Throwable t) {
            failed = true;
            LOG.error("{} (the TV will show static). WaterMedia API mismatch?", msg, t);
            release();
        }
    }

    // ------------------------------------------------------------------ WaterMedia 3 helpers
    private static boolean isLoaded(Object mrl) throws Exception {
        Method status = first(mrl.getClass(), new String[]{"status", "getStatus"});
        if (status == null) return true;
        String s = String.valueOf(status.invoke(mrl));
        if (s.contains("FAIL") || s.contains("ERROR")) throw new IllegalStateException("Media failed to load: " + s);
        return s.contains("LOADED") || s.contains("READY");
    }

    /** PlayerAPI.player(mrl, () -> PlayerAPI.glEngine(renderThread, executor), () -> PlayerAPI.alEngine()) */
    private static Object createPlayer(Object mrl, Thread renderThread) throws Exception {
        Class<?> api = Class.forName("org.watermedia.api.player.PlayerAPI");
        Method glEngine = find(api, "glEngine", 2);
        Method alEngine = find(api, "alEngine", 0);
        Method player = null;
        for (Method m : api.getMethods()) {
            if (m.getName().equals("player") && m.getParameterCount() == 3
                    && m.getParameterTypes()[0].isInstance(mrl)) { player = m; break; }
        }
        if (player == null || glEngine == null) throw new IllegalStateException("PlayerAPI.player / glEngine not found");
        Executor exec = Minecraft.getInstance();
        Supplier<Object> gfx = () -> invokeUnchecked(glEngine, renderThread, exec);
        Supplier<Object> sfx = () -> alEngine == null ? null : invokeUnchecked(alEngine);
        Class<?>[] p = player.getParameterTypes();
        Object a1 = Supplier.class.isAssignableFrom(p[1]) ? gfx : gfx.get();
        Object a2 = Supplier.class.isAssignableFrom(p[2]) ? sfx : sfx.get();
        return player.invoke(null, mrl, a1, a2);
    }

    private static Object invokeUnchecked(Method m, Object... args) {
        try {
            return m.invoke(null, args);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // ------------------------------------------------------------------ reflection utils
    private static Class<?> tryClass(String name) {
        try { return Class.forName(name); } catch (Throwable t) { return null; }
    }

    private static Method find(Class<?> c, String name, int params) {
        for (Method m : c.getMethods()) if (m.getName().equals(name) && m.getParameterCount() == params) return m;
        return null;
    }

    private static Method first(Class<?> c, String[] names) {
        for (String n : names) {
            Method m = find(c, n, 0);
            if (m != null) return m;
        }
        return null;
    }

    // ------------------------------------------------------------------ sources
    private static URI resolve(String source) throws Exception {
        if (TvBlockEntity.SUMMON_SOURCE.equals(source)) return summonVideo().toUri();
        if (source.matches("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) return URI.create(source);
        return Paths.get(source).toAbsolutePath().toUri();             // plain local file path
    }

    /**
     * The bundled summon video is copied out of the jar once, to <game folder>/tvhorror/summon.mp4
     * (video decoders can't read inside a jar). Replace that file to use your own summon video.
     */
    private static Path summonVideo() throws Exception {
        Path target = FMLPaths.GAMEDIR.get().resolve(TvHorror.MODID).resolve("summon.mp4");
        if (!Files.exists(target)) {
            Files.createDirectories(target.getParent());
            try (InputStream in = TvVideoManager.class.getResourceAsStream("/assets/tvhorror/videos/summon.mp4")) {
                if (in == null) throw new IllegalStateException("summon.mp4 missing from the mod jar");
                Files.copy(in, target);
            }
        }
        return target;
    }
}
