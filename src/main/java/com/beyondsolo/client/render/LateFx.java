package com.beyondsolo.client.render;

import com.beyondsolo.BeyondSolo;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Skill effects under a shader pack.
 *
 * <p>A shader pack (Iris) draws the world through its own programs and leaves out anything drawn with a program it
 * does not know, which is every effect drawn with the mod's own shaders: blades, beams, magic circles, flames and
 * glows simply vanished. And what it does draw, it lights, fogs and grades like the land, which washes glows out.
 * So while a shader pack draws the world, the mod's effect types ({@link #create}) are not drawn where they come up:
 * their vertices are kept with the camera, fog and colour they were made with, and drawn once the pack has finished
 * its last pass, over its finished picture, tested against the scene's depth. They look the same as without a pack,
 * full bright, and are hidden behind whatever stands in front of them as before. Nothing changes without a pack.</p>
 *
 * <p>What is drawn with the sky (a dimension's own sky, and up to the end of the sky stage: a domain's sky) is drawn at
 * the far end of the depth range, so it only shows where the sky does. In the pack's shadow pass the effect types draw
 * nothing: light casts no shadow.</p>
 *
 * <p>Iris also holds back what is drawn into the level's own buffers after its entity pass until the next frame, with
 * or without a pack, so world effects draw through {@link #buffers()} instead, which draws at once.</p>
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID, value = Dist.CLIENT)
public final class LateFx {
    private record Entry(RenderType type, MeshData mesh, Matrix4f modelView, Matrix4f projection, VertexSorting sorting,
                         float fogStart, float fogEnd, FogShape fogShape, float[] fogColor, float[] color, boolean sky) {}

    private static final List<Entry> ENTRIES = new ArrayList<>();
    /** Copies of the kept vertices, freed as they are drawn. */
    private static ByteBufferBuilder store;
    private static MultiBufferSource.BufferSource own;
    /** The effect type whose state is set up right now, if any: what a draw happening now belongs to. */
    private static RenderType pending;
    /** From the sky stage until the level is done, in a frame a shader pack draws. */
    private static boolean collecting;
    /** While the sky stage's effects are drawn. */
    private static boolean sky;
    private static boolean replaying;

    /**
     * A render type for the mod's own effect shaders: like {@link RenderType#create}, but kept back and drawn after a
     * shader pack's last pass while one draws the world. Not for types drawn with a vanilla shader the pack knows.
     */
    public static RenderType create(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize,
                                    RenderType.CompositeState.CompositeStateBuilder state) {
        RenderType[] self = new RenderType[1];
        state.setOutputState(new RenderStateShard.OutputStateShard("beyondsolo_late", () -> pending = self[0], () -> pending = null));
        self[0] = RenderType.create(name, format, mode, bufferSize, false, false, state.createCompositeState(false));
        return self[0];
    }

    /**
     * The buffers world effects draw into from a level stage event. With Iris installed it is one of the mod's own
     * that draws a batch as soon as it is ended (Iris's stand-in for the level's buffers keeps it to the next frame);
     * otherwise the level's buffers.
     */
    public static MultiBufferSource.BufferSource buffers() {
        if (!Iris.LOADED) return Minecraft.getInstance().renderBuffers().bufferSource();
        if (own == null) own = MultiBufferSource.immediate(new ByteBufferBuilder(1 << 18));
        return own;
    }

    /**
     * Whether a shader pack is drawing its shadow map: the world, entities included, drawn again from the sun. A
     * renderer that remembers something from frame to frame (a trail) must not remember what it is drawn as there.
     */
    public static boolean shadowPass() {
        return Iris.LOADED && Iris.shadowPass();
    }

    /**
     * Called by {@code RenderTypeMixin} for every batch a render type draws. True when the batch was taken (kept for
     * later, or dropped in the shadow pass) and must not be drawn now; it is closed then.
     */
    public static boolean capture(MeshData mesh) {
        RenderType type = pending;
        if (type == null || replaying || !Iris.LOADED) return false;
        MeshData.DrawState state = mesh.drawState();
        if (state.format() != type.format() || state.mode() != type.mode()) return false;
        if (Iris.shadowPass()) {
            mesh.close();
            return true;
        }
        if (!collecting || mesh.indexBuffer() != null) return false;
        ByteBuffer vertices = mesh.vertexBuffer();
        int bytes = vertices.remaining();
        if (store == null) store = new ByteBufferBuilder(1 << 18);
        long to = store.reserve(bytes);
        MemoryUtil.memCopy(MemoryUtil.memAddress(vertices), to, bytes);
        ByteBufferBuilder.Result copy = store.build();
        mesh.close();
        if (copy == null) return true;
        float[] fog = RenderSystem.getShaderFogColor(), color = RenderSystem.getShaderColor();
        ENTRIES.add(new Entry(type, new MeshData(copy, state), new Matrix4f(RenderSystem.getModelViewMatrix()),
                new Matrix4f(RenderSystem.getProjectionMatrix()), RenderSystem.getVertexSorting(),
                RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd(), RenderSystem.getShaderFogShape(),
                fog.clone(), color.clone(), sky));
        return true;
    }

    /** Called by {@code LevelRendererMixin} as the level starts drawing, before its sky. */
    public static void levelStart() {
        if (!Iris.LOADED) return;
        discard();
        pending = null;
        collecting = Iris.packInUse();
        sky = collecting;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void levelEnd(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || !Iris.LOADED) return;
        if (own != null) own.endBatch();
        if (!collecting) return;
        collecting = false;
        sky = false;
        replay();
    }

    /** Whatever an effect left in the mod's buffers is drawn in its own stage, under that stage's camera. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void stageEnd(RenderLevelStageEvent event) {
        if (own != null) own.endBatch();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) sky = false;
    }

    @SubscribeEvent
    static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        discard();
        collecting = false;
        sky = false;
    }

    /** Draws everything kept this frame over the pack's finished picture. */
    private static void replay() {
        if (ENTRIES.isEmpty()) return;
        Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sorting = RenderSystem.getVertexSorting();
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        FogShape fogShape = RenderSystem.getShaderFogShape();
        float[] fogColor = RenderSystem.getShaderFogColor().clone(), color = RenderSystem.getShaderColor().clone();
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        replaying = true;
        int drawn = 0;
        try {
            for (Entry e : ENTRIES) {
                view.set(e.modelView);
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setProjectionMatrix(e.projection, e.sorting);
                RenderSystem.setShaderFogStart(e.fogStart);
                RenderSystem.setShaderFogEnd(e.fogEnd);
                RenderSystem.setShaderFogShape(e.fogShape);
                RenderSystem.setShaderFogColor(e.fogColor[0], e.fogColor[1], e.fogColor[2], e.fogColor[3]);
                RenderSystem.setShaderColor(e.color[0], e.color[1], e.color[2], e.color[3]);
                if (e.sky) {
                    // the sky stage drew before the land, which covered it: at the far end of the depth range it
                    // passes the depth test only where nothing was drawn, which is where the sky shows
                    RenderSystem.enableDepthTest();
                    RenderSystem.depthFunc(GL11.GL_LEQUAL);
                    GL11.glDepthRange(1, 1);
                }
                e.type.setupRenderState();
                drawn++;
                BufferUploader.drawWithShader(e.mesh);
                e.type.clearRenderState();
                if (e.sky) GL11.glDepthRange(0, 1);
            }
        } finally {
            replaying = false;
            for (int i = drawn; i < ENTRIES.size(); i++) ENTRIES.get(i).mesh.close();
            ENTRIES.clear();
            GL11.glDepthRange(0, 1);
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            RenderSystem.setShaderFogShape(fogShape);
            RenderSystem.setShaderFogColor(fogColor[0], fogColor[1], fogColor[2], fogColor[3]);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableCull();
        }
    }

    /** Drops whatever a frame left kept (one that never reached the end of the level). */
    private static void discard() {
        if (ENTRIES.isEmpty()) return;
        ENTRIES.clear();
        if (store != null) store.discard();
    }

    /** Iris, looked up by reflection: the mod needs nothing of it to build or to run without it. */
    private static final class Iris {
        static final boolean LOADED;
        private static final MethodHandle PACK_IN_USE, SHADOW_PASS;

        static {
            MethodHandle pack = null, shadow = null;
            if (ModList.get() != null && ModList.get().isLoaded("iris")) {
                try {
                    Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    Object instance = api.getMethod("getInstance").invoke(null);
                    MethodType bool = MethodType.methodType(boolean.class);
                    pack = MethodHandles.publicLookup().findVirtual(api, "isShaderPackInUse", bool).bindTo(instance);
                    shadow = MethodHandles.publicLookup().findVirtual(api, "isRenderingShadowPass", bool).bindTo(instance);
                } catch (Throwable t) {
                    BeyondSolo.LOGGER.warn("Iris is installed but its API could not be found; skill effects may not show under shader packs", t);
                    pack = shadow = null;
                }
            }
            PACK_IN_USE = pack;
            SHADOW_PASS = shadow;
            LOADED = pack != null;
        }

        static boolean packInUse() {
            try {
                return (boolean) PACK_IN_USE.invokeExact();
            } catch (Throwable t) {
                return false;
            }
        }

        static boolean shadowPass() {
            try {
                return (boolean) SHADOW_PASS.invokeExact();
            } catch (Throwable t) {
                return false;
            }
        }
    }

    private LateFx() {}
}
