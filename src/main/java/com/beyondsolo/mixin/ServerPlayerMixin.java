package com.beyondsolo.mixin;

import com.beyondsolo.duel.PlayerDuels;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Two hunters fighting a duel ({@link PlayerDuels}) may hurt each other whatever the server's PvP setting or their
 * teams say: the check sits in front of every event in {@code ServerPlayer#hurt}, so no listener could let it through.
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {
    @Inject(method = "canHarmPlayer", at = @At("HEAD"), cancellable = true)
    private void beyondsolo$duelists(Player other, CallbackInfoReturnable<Boolean> cir) {
        if (PlayerDuels.foes((ServerPlayer) (Object) this, other)) cir.setReturnValue(true);
    }
}
