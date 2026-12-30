package com.github.dumann089.theatricalextralights.client.render.beam.raymarch;

import com.github.dumann089.theatricalextralights.client.IrisCompat;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

/**
 * One depth-buffer snapshot per frame for screen-space raymarch &amp; gobo projection occlusion.
 *
 * <p>Matches the exact GL internal format of Minecraft's / Iris's main depth attachment
 * ({@code GL_DEPTH_COMPONENT24}, {@code GL_DEPTH24_STENCIL8}, {@code GL_DEPTH32F_STENCIL8},
 * {@code GL_DEPTH_COMPONENT32F}, etc.) so {@code glBlitFramebuffer(GL_DEPTH_BUFFER_BIT)}
 * succeeds cleanly under vanilla, NeoForge stencil targets, Sodium, and Iris/Complementary
 * shaders without {@code GL_INVALID_OPERATION} or per-frame reflection.
 */
public final class SceneDepthCopy {
    private static int copyFboId = 0;
    private static int copyDepthTexId = 0;
    private static boolean fboComplete = false;
    private static boolean capturedThisFrame = false;

    private static int lastWidth = -1;
    private static int lastHeight = -1;
    private static int lastInternalFormat = -1;
    private static int lastSourceDepthTexId = -1;
    private static boolean lastShadersActive = false;

    private SceneDepthCopy() {}

    public static void beginFrame() {
        capturedThisFrame = false;
    }

    public static void capture() {
        if (capturedThisFrame) return;

        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        if (main == null || main.frameBufferId == 0 || main.getDepthTextureId() == 0) {
            capturedThisFrame = false;
            return;
        }

        int srcDepthTex = main.getDepthTextureId();
        boolean shadersActive = IrisCompat.isShadersActive();

        int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);

        if (copyFboId == 0
                || srcDepthTex != lastSourceDepthTexId
                || main.width != lastWidth
                || main.height != lastHeight
                || shadersActive != lastShadersActive) {
            reallocateMatching(srcDepthTex, main.width, main.height, shadersActive);
        }

        if (!fboComplete || copyFboId == 0 || copyDepthTexId == 0) {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
            capturedThisFrame = false;
            return;
        }

        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copyFboId);
        GL30.glBlitFramebuffer(
                0, 0, lastWidth, lastHeight,
                0, 0, lastWidth, lastHeight,
                GL11.GL_DEPTH_BUFFER_BIT,
                GL11.GL_NEAREST
        );

        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);

        capturedThisFrame = true;
    }

    public static int getDepthTextureId() {
        if (!fboComplete || !capturedThisFrame || copyDepthTexId == 0) return 0;
        return copyDepthTexId;
    }

    public static boolean hasDepth() {
        return fboComplete && capturedThisFrame && copyDepthTexId != 0;
    }

    public static void clear() {
        capturedThisFrame = false;
        fboComplete = false;
        lastWidth = -1;
        lastHeight = -1;
        lastInternalFormat = -1;
        lastSourceDepthTexId = -1;
        if (copyFboId != 0) {
            GL30.glDeleteFramebuffers(copyFboId);
            copyFboId = 0;
        }
        if (copyDepthTexId != 0) {
            GL11.glDeleteTextures(copyDepthTexId);
            copyDepthTexId = 0;
        }
    }

    private static void reallocateMatching(int srcDepthTex, int fallbackW, int fallbackH, boolean shadersActive) {
        int prevTexBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, srcDepthTex);
        int internalFormat = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
        int texW = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int texH = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);

        int width = texW > 0 ? texW : fallbackW;
        int height = texH > 0 ? texH : fallbackH;
        if (internalFormat == 0 || internalFormat == GL11.GL_DEPTH_COMPONENT) {
            internalFormat = GL14.GL_DEPTH_COMPONENT24;
        }

        lastSourceDepthTexId = srcDepthTex;
        lastShadersActive = shadersActive;

        if (copyFboId != 0 && copyDepthTexId != 0 && fboComplete
                && width == lastWidth && height == lastHeight && internalFormat == lastInternalFormat) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTexBinding);
            return;
        }

        if (copyFboId != 0) {
            GL30.glDeleteFramebuffers(copyFboId);
            copyFboId = 0;
        }
        if (copyDepthTexId != 0) {
            GL11.glDeleteTextures(copyDepthTexId);
            copyDepthTexId = 0;
        }
        fboComplete = false;

        if (width <= 0 || height <= 0) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTexBinding);
            return;
        }

        int pixelFormat;
        int pixelType;
        int attachment;
        switch (internalFormat) {
            case GL30.GL_DEPTH24_STENCIL8 -> {
                pixelFormat = GL30.GL_DEPTH_STENCIL;
                pixelType = GL30.GL_UNSIGNED_INT_24_8;
                attachment = GL30.GL_DEPTH_STENCIL_ATTACHMENT;
            }
            case GL30.GL_DEPTH32F_STENCIL8 -> {
                pixelFormat = GL30.GL_DEPTH_STENCIL;
                pixelType = GL30.GL_FLOAT_32_UNSIGNED_INT_24_8_REV;
                attachment = GL30.GL_DEPTH_STENCIL_ATTACHMENT;
            }
            case GL30.GL_DEPTH_COMPONENT32F -> {
                pixelFormat = GL11.GL_DEPTH_COMPONENT;
                pixelType = GL11.GL_FLOAT;
                attachment = GL30.GL_DEPTH_ATTACHMENT;
            }
            case GL14.GL_DEPTH_COMPONENT16 -> {
                pixelFormat = GL11.GL_DEPTH_COMPONENT;
                pixelType = GL11.GL_UNSIGNED_SHORT;
                attachment = GL30.GL_DEPTH_ATTACHMENT;
            }
            case GL14.GL_DEPTH_COMPONENT32 -> {
                pixelFormat = GL11.GL_DEPTH_COMPONENT;
                pixelType = GL11.GL_UNSIGNED_INT;
                attachment = GL30.GL_DEPTH_ATTACHMENT;
            }
            default -> {
                internalFormat = GL14.GL_DEPTH_COMPONENT24;
                pixelFormat = GL11.GL_DEPTH_COMPONENT;
                pixelType = GL11.GL_UNSIGNED_INT;
                attachment = GL30.GL_DEPTH_ATTACHMENT;
            }
        }

        copyDepthTexId = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, copyDepthTexId);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, width, height, 0, pixelFormat, pixelType, 0L);

        copyFboId = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, copyFboId);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, attachment, GL11.GL_TEXTURE_2D, copyDepthTexId, 0);
        GL11.glDrawBuffer(GL11.GL_NONE);
        GL11.glReadBuffer(GL11.GL_NONE);

        fboComplete = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE;
        lastWidth = width;
        lastHeight = height;
        lastInternalFormat = internalFormat;

        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTexBinding);
    }
}
