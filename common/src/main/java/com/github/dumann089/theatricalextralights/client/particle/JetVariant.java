package com.github.dumann089.theatricalextralights.client.particle;
import com.mojang.serialization.Codec;

public enum JetVariant {
    JET1,
    JET2,
    JET3,
    JET4,
    JETCone,
    JETBloom,
    JETFog,
    JETFan;


    public static final Codec<JetVariant> CODEC =
            Codec.STRING.xmap(
                    JetVariant::fromName,
                    JetVariant::name
            );

    public static JetVariant fromName(String name) {
        if (name != null) {
            for (JetVariant variant : values()) {
                if (variant.name().equalsIgnoreCase(name)) {
                    return variant;
                }
            }
        }
        return JET1;
    }
}
