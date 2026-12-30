package com.github.dumann089.theatricalextralights.neoforge;

import com.github.dumann089.theatricalextralights.client.followspot.FollowspotCameraAccess;
import com.github.dumann089.theatricalextralights.client.followspot.FollowspotFixtureCameraSession;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;

public final class FollowspotCameraNeoForge {

    private static boolean registered;

    private FollowspotCameraNeoForge() {
    }

    public static void ensureRegistered() {
        if (registered) {
            return;
        }
        registered = true;
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, FollowspotCameraNeoForge::onComputeCameraAngles);
    }

    private static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        FollowspotFixtureCameraSession session = FollowspotFixtureCameraSession.getActive();
        if (session == null) {
            return;
        }
        FollowspotFixtureCameraSession.CameraState state = session.getCameraState();
        if (state == null) {
            return;
        }
        FollowspotCameraAccess.trySetPosition(event.getCamera(), state.position());
        event.setYaw(state.yaw());
        event.setPitch(state.pitch());
        event.setRoll(0.0f);
    }
}
