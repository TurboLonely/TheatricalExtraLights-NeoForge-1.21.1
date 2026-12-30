package com.github.dumann089.theatricalextralights.client.blockentities;

import com.github.dumann089.theatricalextralights.blockentities.interfaces.HasGobo;
import com.github.dumann089.theatricalextralights.client.CustomGoboLoader;
import com.github.dumann089.theatricalextralights.client.ModShaders;
import com.github.dumann089.theatricalextralights.client.gobo.GoboWheelAnimator;
import com.github.dumann089.theatricalextralights.client.render.beam.BeamRenderData;
import com.github.dumann089.theatricalextralights.client.render.beam.FramingShutterRender;
import com.github.dumann089.theatricalextralights.client.render.beam.ProfileHeadRender;
import com.github.dumann089.theatricalextralights.client.render.beam.raymarch.RaymarchBeamRenderer;
import com.github.dumann089.theatricalextralights.client.render.beam.raymarch.SceneDepthCopy;
import com.github.dumann089.theatricalextralights.client.render.beam.shadow.BeamShadowOccluders;
import com.github.dumann089.theatricalextralights.config.TheatricalExtraLightsConfig;
import com.github.dumann089.theatricalextralights.util.FixtureMountTransform;
import com.github.dumann089.theatricalextralights.util.FramingShutterState;
import com.github.dumann089.theatricalextralights.util.GlobalGoboManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import dev.imabad.theatrical.blockentities.light.BaseLightBlockEntity;
import dev.imabad.theatrical.blocks.HangableBlock;
import dev.imabad.theatrical.client.LazyRenderers;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

public class GoboGPUProjector {
    private static int pendingProjectors = 0;
    private static final List<ProjectorJob> IRIS_JOBS = new ArrayList<>();

    private static final Vector4f SHARED_POS = new Vector4f();
    private static final Vector4f SHARED_DIR = new Vector4f();
    private static final Vector4f SHARED_U = new Vector4f();
    private static final Vector4f SHARED_V = new Vector4f();
    private static final Matrix4f SHARED_VIEW_MAT = new Matrix4f();
    private static final Matrix4f SHARED_INV_PROJ = new Matrix4f();

    private final Vector4f tmpPos = new Vector4f();
    private final Vector4f tmpDir = new Vector4f();
    private final Vector4f tmpU = new Vector4f();
    private final Vector4f tmpV = new Vector4f();

    private record ProjectorJob(
            BlockPos blockPos,
            Vec3 origin,
            Vec3 beamDir,
            Vec3 axisU,
            Vec3 axisV,
            float tanHalfAngle,
            float maxDistance,
            float baseRadius,
            float rotation,
            float wheelTransition,
            float intensity,
            float focus,
            int color,
            boolean hasOcclusion,
            Vec3 occlusionPos,
            Vec3 occlusionNormal,
            ResourceLocation texture,
            ResourceLocation nextTexture,
            FramingShutterState.Snapshot shutters,
            BeamRenderData.Animation animation,
            BeamShadowOccluders.Snapshot shadows
    ) {
    }

    public static boolean hasPendingProjectors() {
        return pendingProjectors > 0;
    }

    public static boolean hasPendingIrisProjectors() {
        return !IRIS_JOBS.isEmpty();
    }

    public static void clearIrisQueue() {
        IRIS_JOBS.clear();
    }

    public static void clearAllPending() {
        pendingProjectors = 0;
        IRIS_JOBS.clear();
    }

    public static void renderIrisPostFinal(Camera camera, float partialTick) {
        if (IRIS_JOBS.isEmpty()) {
            return;
        }
        try {
            for (int i = 0; i < IRIS_JOBS.size(); i++) {
                renderProjectorJob(IRIS_JOBS.get(i), camera);
            }
        } finally {
            IRIS_JOBS.clear();
        }
    }

    public <T extends BlockEntity & HasGobo> void render(
            T be, MultiBufferSource multiBufferSource, Direction facing, float partialTicks,
            boolean isFlipped, BlockState blockState, boolean isHanging, Vec3 localLensOffset,
            float[] panPivot, float[] tiltPivot, float[] structuralTransform,
            float minAngle, float maxAngle, float smoothPan, float smoothTilt, float baseRadius) {
        if (be.getLevel() == null) return;

        PoseStack fixtureStack = new PoseStack();
        applyFixtureOrientation(
                fixtureStack,
                (BaseLightBlockEntity) be,
                facing,
                isFlipped,
                blockState,
                isHanging,
                smoothPan,
                smoothTilt,
                panPivot,
                tiltPivot,
                structuralTransform
        );

        fixtureStack.translate(localLensOffset.x, localLensOffset.y, localLensOffset.z);
        Matrix4f fixtureMatrix = fixtureStack.last().pose();

        tmpPos.set(0f, 0f, 0f, 1f);
        fixtureMatrix.transform(tmpPos);
        tmpDir.set(0f, 0f, -1f, 0f);
        fixtureMatrix.transform(tmpDir);
        tmpDir.normalize();
        tmpU.set(1f, 0f, 0f, 0f);
        fixtureMatrix.transform(tmpU);
        tmpU.normalize();
        tmpV.set(0f, 1f, 0f, 0f);
        fixtureMatrix.transform(tmpV);
        tmpV.normalize();

        Vec3 origin = Vec3.atLowerCornerOf(be.getBlockPos()).add(tmpPos.x(), tmpPos.y(), tmpPos.z());
        Vec3 baseDir = new Vec3(tmpDir.x(), tmpDir.y(), tmpDir.z()).normalize();
        Vec3 baseU = new Vec3(tmpU.x(), tmpU.y(), tmpU.z()).normalize();
        Vec3 baseV = new Vec3(tmpV.x(), tmpV.y(), tmpV.z()).normalize();

        renderWithPose(be, partialTicks, origin, baseDir, baseU, baseV, minAngle, maxAngle, baseRadius);
    }

    /**
     * Renders gobo projection directly from a precomputed world-space lens frame
     * (guarantees exact alignment with VolumetricBeamRenderer / RaymarchBeamRenderer).
     */
    public <T extends BlockEntity & HasGobo> void renderWithPose(
            T be, float partialTicks,
            Vec3 origin, Vec3 baseDir, Vec3 baseU, Vec3 baseV,
            float minAngle, float maxAngle, float baseRadius) {
        if (be.getLevel() == null || ModShaders.goboProjectorShader == null) return;
        float intensity = be.getPartialIntensity(partialTicks) / 255.0f;
        if (intensity <= 0.0f) return;

        int targetSlot = be.getGobo();
        if (targetSlot < 0) return;

        GoboWheelAnimator animator = be.getGoboAnimator();
        animator.updateTarget(be.getGoboLibrary(), targetSlot);
        float virtualSlot = animator.snapshotVirtualSlot();

        int outgoingSlot = animator.getOutgoingSlot(be.getGoboLibrary(), virtualSlot);
        int incomingSlot = animator.getIncomingSlot(be.getGoboLibrary(), virtualSlot);
        float wheelTransition = animator.getShaderProgress(be.getGoboLibrary(), virtualSlot);

        ResourceLocation texture = resolveGoboTexture(be, outgoingSlot);
        ResourceLocation nextTexture = resolveGoboTexture(be, incomingSlot);
        if (texture == null) return;
        if (nextTexture == null) nextTexture = texture;

        float zoomNorm = be.getPartialZoom(partialTicks) / 255.0f;
        float coneHalfAngle = minAngle + zoomNorm * (maxAngle - minAngle);
        float tanHalfAngle = (float) Math.tan(Math.toRadians(coneHalfAngle));
        float maxDistance = TheatricalExtraLightsConfig.getMaxGoboDistance();

        List<Vec3[]> frames = ProfileHeadRender.prismFrames(baseDir, baseU, baseV, be, partialTicks);
        intensity *= ProfileHeadRender.prismIntensity(frames.size());

        boolean irisActive = ModShaders.isIrisShaderpackActive();

        for (int facetIdx = 0; facetIdx < frames.size(); facetIdx++) {
            Vec3[] frame = frames.get(facetIdx);
            Vec3 beamDir = frame[0];
            Vec3 axisU = frame[1];
            Vec3 axisV = frame[2];

            Vec3 rayStart = origin.add(beamDir.scale(0.35f));
            Vec3 rayEnd = origin.add(beamDir.scale(maxDistance));
            BlockHitResult hitResult = be.getLevel().clip(new ClipContext(
                    rayStart, rayEnd, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));

            boolean hasOcclusion = hitResult.getType() != HitResult.Type.MISS;
            Vec3 finalOcclusionPos = hasOcclusion ? hitResult.getLocation() : Vec3.ZERO;

            Direction hitDirection = hasOcclusion ? hitResult.getDirection() : Direction.UP;
            Vec3 finalOcclusionNormal = new Vec3(hitDirection.getStepX(), hitDirection.getStepY(), hitDirection.getStepZ()).normalize();

            float finalFocus = Math.min(1.0f, (be.getFocus() + be.getFrost()) / 255.0f);
            float finalRotation = be.getGoboRotation();
            FramingShutterState.Snapshot finalShutters = FramingShutterRender.snapshot(be, partialTicks);
            ResourceLocation animTex = be.getAnimationTexture();
            BeamRenderData.Animation finalAnimation =
                    animTex == null ? null : new BeamRenderData.Animation(
                            animTex, be.getAnimationAngleDeg(), be.getAnimationOffset(partialTicks));

            BlockPos finalBlockPos = be.getBlockPos();
            float shadowLen = Math.min(
                    TheatricalExtraLightsConfig.getVolumetricBeamDistance(),
                    hasOcclusion ? (float) finalOcclusionPos.distanceTo(origin) + 4.0f : maxDistance
            );
            BeamShadowOccluders.Snapshot finalShadows =
                    TheatricalExtraLightsConfig.isBeamShadowsEnabled()
                            ? BeamShadowOccluders.get(
                                    be.getLevel(), finalBlockPos, origin, beamDir, axisU, axisV,
                                    shadowLen, tanHalfAngle, baseRadius,
                                    1.0f, 1.0f, partialTicks, facetIdx)
                            : null;
            int finalColor = be.getColour() == 0 ? 0xFFFFFF : be.getColour();

            ProjectorJob job = new ProjectorJob(
                    finalBlockPos, origin, beamDir, axisU, axisV,
                    tanHalfAngle, maxDistance, baseRadius,
                    finalRotation, wheelTransition, intensity, finalFocus, finalColor,
                    hasOcclusion, finalOcclusionPos, finalOcclusionNormal,
                    texture, nextTexture, finalShutters, finalAnimation, finalShadows
            );

            if (irisActive) {
                if (IRIS_JOBS.isEmpty() && !RaymarchBeamRenderer.hasIrisPendingBeams()) {
                    SceneDepthCopy.beginFrame();
                    BeamShadowOccluders.beginFrame();
                }
                IRIS_JOBS.add(job);
            } else {
                if (pendingProjectors == 0 && !RaymarchBeamRenderer.hasPendingBeams()) {
                    SceneDepthCopy.beginFrame();
                    BeamShadowOccluders.beginFrame();
                }
                pendingProjectors++;

                LazyRenderers.addLazyRender(new LazyRenderers.LazyRenderer() {
                    @Override
                    public void render(MultiBufferSource.BufferSource bufferSource, PoseStack poseStack, Camera camera, float partialTick) {
                        try {
                            renderProjectorJob(job, camera);
                        } finally {
                            pendingProjectors = Math.max(0, pendingProjectors - 1);
                        }
                    }

                    @Override
                    public Vec3 getPos(float partialTick) {
                        return job.blockPos().getCenter();
                    }
                });
            }
        }
    }

    private static void renderProjectorJob(ProjectorJob job, Camera camera) {
        Minecraft mc = Minecraft.getInstance();
        ShaderInstance shader = ModShaders.goboProjectorShader;
        if (shader == null || mc.getMainRenderTarget() == null) return;

        // Behind-camera cone culling (skip fullscreen quad when beam is completely behind viewer)
        Vec3 cameraPos = camera.getPosition();
        Vector3f look = camera.getLookVector();
        float cullLen = Math.min(job.maxDistance(), 96.0f);
        float endR = job.baseRadius() + cullLen * job.tanHalfAngle();
        double mx = job.origin().x + job.beamDir().x * cullLen * 0.5 - cameraPos.x;
        double my = job.origin().y + job.beamDir().y * cullLen * 0.5 - cameraPos.y;
        double mz = job.origin().z + job.beamDir().z * cullLen * 0.5 - cameraPos.z;
        double boundR = Math.hypot(cullLen * 0.5, endR) + 1.0;
        if (mx * look.x() + my * look.y() + mz * look.z() < -boundR) {
            return;
        }

        // Sample copied depth buffer instead of active FBO depth attachment (eliminates GL read-while-bound UB
        // and guarantees identical water-surface depth between volumetric beam and gobo projection).
        SceneDepthCopy.capture();
        if (!SceneDepthCopy.hasDepth()) return;
        int depthTexture = SceneDepthCopy.getDepthTextureId();

        // Match exact camera rotation in RenderSystem.getModelViewMatrix() (same view space as RaymarchBeamRenderer).
        SHARED_VIEW_MAT.set(RenderSystem.getModelViewMatrix());

        SHARED_POS.set((float) (job.origin().x - cameraPos.x), (float) (job.origin().y - cameraPos.y), (float) (job.origin().z - cameraPos.z), 1.0f);
        SHARED_VIEW_MAT.transform(SHARED_POS);
        SHARED_DIR.set((float) job.beamDir().x, (float) job.beamDir().y, (float) job.beamDir().z, 0.0f);
        SHARED_VIEW_MAT.transform(SHARED_DIR);
        SHARED_DIR.normalize();
        SHARED_U.set((float) job.axisU().x, (float) job.axisU().y, (float) job.axisU().z, 0.0f);
        SHARED_VIEW_MAT.transform(SHARED_U);
        SHARED_U.normalize();
        SHARED_V.set((float) job.axisV().x, (float) job.axisV().y, (float) job.axisV().z, 0.0f);
        SHARED_VIEW_MAT.transform(SHARED_V);
        SHARED_V.normalize();

        shader.safeGetUniform("LightPos").set(SHARED_POS.x(), SHARED_POS.y(), SHARED_POS.z());
        shader.safeGetUniform("LightDir").set(SHARED_DIR.x(), SHARED_DIR.y(), SHARED_DIR.z());
        shader.safeGetUniform("AxisU").set(SHARED_U.x(), SHARED_U.y(), SHARED_U.z());
        shader.safeGetUniform("AxisV").set(SHARED_V.x(), SHARED_V.y(), SHARED_V.z());
        shader.safeGetUniform("TanHalfAngle").set(job.tanHalfAngle());
        shader.safeGetUniform("MaxLen").set(job.maxDistance());
        shader.safeGetUniform("MaxGoboDist").set(job.maxDistance());
        shader.safeGetUniform("GoboRotation").set(job.rotation());
        shader.safeGetUniform("WheelTransition").set(job.wheelTransition());
        shader.safeGetUniform("Intensity").set(job.intensity());
        shader.safeGetUniform("Focus").set(job.focus());
        shader.safeGetUniform("BaseRadius").set(job.baseRadius());
        FramingShutterRender.applyUniforms(shader, job.shutters());
        RaymarchBeamRenderer.applyAnimationUniforms(shader, job.animation());
        RaymarchBeamRenderer.applyShadowUniforms(shader, job.shadows());
        shader.safeGetUniform("LightPosW").set((float) job.origin().x, (float) job.origin().y, (float) job.origin().z);
        shader.safeGetUniform("LightDirW").set((float) job.beamDir().x, (float) job.beamDir().y, (float) job.beamDir().z);
        shader.safeGetUniform("AxisUW").set((float) job.axisU().x, (float) job.axisU().y, (float) job.axisU().z);
        shader.safeGetUniform("AxisVW").set((float) job.axisV().x, (float) job.axisV().y, (float) job.axisV().z);

        if (job.hasOcclusion()) {
            SHARED_POS.set((float) (job.occlusionPos().x - cameraPos.x), (float) (job.occlusionPos().y - cameraPos.y), (float) (job.occlusionPos().z - cameraPos.z), 1.0f);
            SHARED_VIEW_MAT.transform(SHARED_POS);
            shader.safeGetUniform("OcclusionPos").set(SHARED_POS.x(), SHARED_POS.y(), SHARED_POS.z());

            SHARED_DIR.set((float) job.occlusionNormal().x, (float) job.occlusionNormal().y, (float) job.occlusionNormal().z, 0.0f);
            SHARED_VIEW_MAT.transform(SHARED_DIR);
            SHARED_DIR.normalize();
            shader.safeGetUniform("OcclusionNormal").set(SHARED_DIR.x(), SHARED_DIR.y(), SHARED_DIR.z());
            shader.safeGetUniform("OcclusionEnabled").set(1.0f);
        } else {
            shader.safeGetUniform("OcclusionPos").set(0.0f, 0.0f, 0.0f);
            shader.safeGetUniform("OcclusionNormal").set(0.0f, 1.0f, 0.0f);
            shader.safeGetUniform("OcclusionEnabled").set(0.0f);
        }

        int r = (job.color() >> 16) & 0xFF;
        int g = (job.color() >> 8) & 0xFF;
        int b = job.color() & 0xFF;
        shader.safeGetUniform("LightColor").set(r / 255.0f, g / 255.0f, b / 255.0f);
        shader.safeGetUniform("ScreenSize").set((float) mc.getMainRenderTarget().width, (float) mc.getMainRenderTarget().height);

        SHARED_INV_PROJ.set(RenderSystem.getProjectionMatrix()).invert();
        shader.safeGetUniform("InvProjMat").set(SHARED_INV_PROJ);

        RenderType renderType = ModShaders.getGoboRenderType(job.texture());
        renderType.setupRenderState();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.setShader(() -> shader);

        RenderSystem.setShaderTexture(0, job.texture());
        RenderSystem.setShaderTexture(1, depthTexture);
        RenderSystem.setShaderTexture(2, job.nextTexture());
        RenderSystem.setShaderTexture(3, job.animation() != null ? job.animation().texture() : job.texture());
        if (job.shadows() != null) {
            RenderSystem.setShaderTexture(4, job.shadows().textureId());
        } else {
            RenderSystem.setShaderTexture(4, job.texture());
        }

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder bb = tess.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        bb.addVertex(-1.0f, -1.0f, 0.0f).setColor(255, 255, 255, 255).setUv(0.0f, 0.0f);
        bb.addVertex(1.0f, -1.0f, 0.0f).setColor(255, 255, 255, 255).setUv(1.0f, 0.0f);
        bb.addVertex(1.0f, 1.0f, 0.0f).setColor(255, 255, 255, 255).setUv(1.0f, 1.0f);
        bb.addVertex(-1.0f, 1.0f, 0.0f).setColor(255, 255, 255, 255).setUv(0.0f, 1.0f);
        BufferUploader.drawWithShader(bb.buildOrThrow());

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        renderType.clearRenderState();
    }

    private ResourceLocation resolveGoboTexture(HasGobo be, int slot) {
        String customFileName = GlobalGoboManager.getCustomGobo(be.getGoboLibrary(), slot);
        if (customFileName != null) {
            ResourceLocation custom = CustomGoboLoader.getOrCreateCustomGobo(customFileName);
            if (custom != null) return custom;
        }
        ResourceLocation texture = be.getGoboLibrary().getTexture(slot);
        if (texture != null) return texture;
        return ResourceLocation.fromNamespaceAndPath("theatricalextralights", "textures/gobos/generic_1/open.png");
    }

    private static void applyFixtureOrientation(
            PoseStack ps,
            BaseLightBlockEntity be,
            Direction facing,
            boolean isFlipped,
            BlockState blockState,
            boolean isHanging,
            float panDeg,
            float tiltDeg,
            float[] pans,
            float[] tilts,
            float[] structuralTransform
    ) {
        // Apply mount transform first in exact parity with FixtureRenderer / preparePoseStack.
        FixtureMountTransform.apply(ps, be);

        ps.translate(0.5f, 0f, 0.5f);

        if (isHanging) {
            Direction hangDir = Direction.UP;

            try {
                hangDir = blockState.getValue(HangableBlock.HANG_DIRECTION);
            } catch (Exception ignored) {
            }

            ps.translate(0, 0.5, 0);

            if (hangDir.getAxis() != Direction.Axis.Y) {
                if (hangDir.getAxis() == Direction.Axis.Z) {
                    ps.mulPose(Axis.ZP.rotationDegrees(90));
                    ps.mulPose(
                            hangDir == Direction.SOUTH
                                    ? Axis.XP.rotationDegrees(-90)
                                    : Axis.XP.rotationDegrees(90)
                    );
                } else {
                    ps.mulPose(Axis.ZN.rotationDegrees(
                            hangDir == Direction.EAST ? -90 : 90
                    ));
                }
            }

            ps.translate(0, -0.5, 0);
        }

        ps.mulPose(Axis.YP.rotationDegrees(facing.toYRot()));
        ps.translate(-0.5f, 0f, -0.5f);

        if (isHanging) {
            ps.translate(
                    structuralTransform[0],
                    structuralTransform[1],
                    structuralTransform[2]
            );
            ps.translate(0, -0.08, 0);
        }

        if (isFlipped) {
            ps.translate(0.5f, 0.5f, 0.5f);
            ps.mulPose(Axis.ZP.rotationDegrees(180));
            ps.translate(-0.5f, -0.5f, -0.5f);
        }

        ps.translate(pans[0], pans[1], pans[2]);
        ps.mulPose(Axis.YP.rotationDegrees(panDeg));
        ps.translate(-pans[0], -pans[1], -pans[2]);

        ps.translate(tilts[0], tilts[1], tilts[2]);

        ps.mulPose(
                isFlipped
                        ? Axis.XP.rotationDegrees(-180)
                        : Axis.XP.rotationDegrees(180)
        );

        ps.mulPose(Axis.XP.rotationDegrees(tiltDeg));
        ps.translate(-tilts[0], -tilts[1], -tilts[2]);
    }
}
