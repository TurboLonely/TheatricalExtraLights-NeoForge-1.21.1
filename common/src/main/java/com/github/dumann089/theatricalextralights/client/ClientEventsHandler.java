package com.github.dumann089.theatricalextralights.client;

import com.github.dumann089.theatricalextralights.client.blockentities.GoboGPUProjector;
import com.github.dumann089.theatricalextralights.client.blockentities.LedFacadeRenderer;
import com.github.dumann089.theatricalextralights.client.firework.DetachedPyroSparks;
import com.github.dumann089.theatricalextralights.client.followspot.FollowspotFixtureCameraSession;
import com.github.dumann089.theatricalextralights.client.render.beam.BeamSpotState;
import com.github.dumann089.theatricalextralights.client.render.beam.raymarch.RaymarchBeamRenderer;
import com.github.dumann089.theatricalextralights.client.render.beam.raymarch.SceneDepthCopy;
import com.github.dumann089.theatricalextralights.client.render.beam.shadow.BeamShadowOccluders;
import com.github.dumann089.theatricalextralights.util.GlobalGoboManager;
import dev.architectury.event.events.client.ClientPlayerEvent;

public class ClientEventsHandler {
    public static void register() {
        ClientPlayerEvent.CLIENT_PLAYER_QUIT.register(player -> clearClientWorldState(true));
    }

    public static void clearClientWorldState(boolean disconnect) {
        if (FollowspotFixtureCameraSession.isActive()) {
            FollowspotFixtureCameraSession.stop();
        }
        if (disconnect) {
            CustomGoboLoader.clearCache();
            GlobalGoboManager.getAllMappings().clear();
            SceneDepthCopy.clear();
        }
        BeamSpotState.clear();
        BeamShadowOccluders.clear();
        RaymarchBeamRenderer.clearPending();
        GoboGPUProjector.clearAllPending();
        LedFacadeRenderer.clearAll();
        WaterJetClientEffects.clearCache();
        Flow2JetClientEffects.clearAll();
        DetachedPyroSparks.clear();
    }
}
