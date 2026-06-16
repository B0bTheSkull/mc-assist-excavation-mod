package com.b0btheskull.assistExcavation.client.excavation;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import com.b0btheskull.assistExcavation.client.Common;

import java.util.List;

/**
 * Draws a line outline around every block the active excavation mode would break, so the player
 * can see the target region before anything is mined. Gated on {@link Common#isPreviewOverlay()}.
 *
 * <p>Ported to the MC 26.2 gizmo pipeline: outlines are submitted as {@link DrawableGizmoPrimitives}
 * line gizmos (absolute world coordinates — the camera transform is applied by the gizmo submit via
 * the {@code CameraRenderState}), replacing the removed {@code ShapeRenderer}/{@code MultiBufferSource}
 * immediate-mode path.
 */
@Environment(EnvType.CLIENT)
public final class PreviewOverlay {
    // ARGB green for the outline, drawn fully opaque.
    private static final int COLOR = 0xFF55FF55;
    // Gizmo line width (tweak to taste; the old path drew 1px hairlines).
    private static final float LINE_WIDTH = 2.0f;

    private PreviewOverlay() {
    }

    public static void register() {
        // COLLECT_SUBMITS is the phase for submitting render nodes (incl. gizmos) for the frame.
        LevelRenderEvents.COLLECT_SUBMITS.register(PreviewOverlay::render);
    }

    private static void render(LevelRenderContext ctx) {
        if (!Common.isPreviewOverlay()) {
            return;
        }
        List<BlockPos> targets = ExcavationHandler.computePreviewTargets();
        if (targets.isEmpty()) {
            return;
        }

        DrawableGizmoPrimitives gizmos = new DrawableGizmoPrimitives();
        for (BlockPos pos : targets) {
            addBoxOutline(gizmos, pos.getX(), pos.getY(), pos.getZ());
        }
        // false = respect depth (don't draw through terrain), matching the old translucent pass.
        gizmos.submit(ctx.submitNodeCollector(), ctx.levelState().cameraRenderState, false);
    }

    /** Adds the 12 edges of the unit cube whose min corner is (x,y,z) as line gizmos. */
    private static void addBoxOutline(DrawableGizmoPrimitives gizmos, int x, int y, int z) {
        double x0 = x, y0 = y, z0 = z;
        double x1 = x + 1, y1 = y + 1, z1 = z + 1;

        // Bottom face (y0)
        line(gizmos, x0, y0, z0, x1, y0, z0);
        line(gizmos, x1, y0, z0, x1, y0, z1);
        line(gizmos, x1, y0, z1, x0, y0, z1);
        line(gizmos, x0, y0, z1, x0, y0, z0);
        // Top face (y1)
        line(gizmos, x0, y1, z0, x1, y1, z0);
        line(gizmos, x1, y1, z0, x1, y1, z1);
        line(gizmos, x1, y1, z1, x0, y1, z1);
        line(gizmos, x0, y1, z1, x0, y1, z0);
        // Vertical edges
        line(gizmos, x0, y0, z0, x0, y1, z0);
        line(gizmos, x1, y0, z0, x1, y1, z0);
        line(gizmos, x1, y0, z1, x1, y1, z1);
        line(gizmos, x0, y0, z1, x0, y1, z1);
    }

    private static void line(DrawableGizmoPrimitives gizmos,
                             double ax, double ay, double az,
                             double bx, double by, double bz) {
        gizmos.addLine(new Vec3(ax, ay, az), new Vec3(bx, by, bz), COLOR, LINE_WIDTH);
    }
}
