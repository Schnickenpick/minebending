package dev.minebending.network;

import dev.minebending.Minebending;
import dev.minebending.bending.Element;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client picked an element on the element screen. Players may always change their own element. */
public record ChooseElementPayload(Element element) implements CustomPacketPayload {
    public static final Type<ChooseElementPayload> TYPE = new Type<>(Minebending.id("choose_element"));
    public static final StreamCodec<FriendlyByteBuf, ChooseElementPayload> CODEC =
            Element.STREAM_CODEC.<FriendlyByteBuf>cast().map(ChooseElementPayload::new, ChooseElementPayload::element);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
