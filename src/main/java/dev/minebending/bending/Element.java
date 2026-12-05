package dev.minebending.bending;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;

/** The four bending elements. A player bends at most one (stored in {@link BendingAttachments#ELEMENT}). */
public enum Element implements StringRepresentable {
    EARTH("earth", ChatFormatting.GREEN),
    FIRE("fire", ChatFormatting.RED),
    AIR("air", ChatFormatting.GRAY),
    WATER("water", ChatFormatting.AQUA);

    public static final Codec<Element> CODEC = StringRepresentable.fromEnum(Element::values);
    public static final StreamCodec<ByteBuf, Element> STREAM_CODEC = ByteBufCodecs.idMapper(i -> values()[i], Element::ordinal);

    private final String id;
    private final ChatFormatting color;

    Element(String id, ChatFormatting color) {
        this.id = id;
        this.color = color;
    }

    @Override
    public String getSerializedName() { return id; }

    public ChatFormatting color() { return color; }

    /** Elements that have moves so far. */
    public boolean implemented() { return this == EARTH || this == FIRE || this == AIR || this == WATER; }

    public static Element byId(String id) {
        for (Element e : values()) if (e.id.equals(id)) return e;
        return null;
    }
}
