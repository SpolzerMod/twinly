package dev.twinly.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.twinly.session.PackReload;
import dev.twinly.session.SessionManager;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps background sessions away from the global screen, renderer and world teardown. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Shadow public @Nullable ClientLevel level;
	@Shadow public @Nullable LocalPlayer player;
	@Shadow public @Nullable MultiPlayerGameMode gameMode;
	@Shadow private @Nullable Entity cameraEntity;

	@Shadow public abstract @Nullable ClientPacketListener getConnection();

	@Shadow public abstract boolean isRunning();

	@Inject(method = "setLevel", at = @At("HEAD"), cancellable = true)
	private void twinly$setLevel(ClientLevel clientLevel, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			this.level = clientLevel;
			ci.cancel();
		}
	}

	@Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
	private void twinly$setScreen(@Nullable Screen screen, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			SessionManager.onBackgroundScreen(screen);
			ci.cancel();
		}
	}

	@Inject(method = "setScreenAndShow", at = @At("HEAD"), cancellable = true)
	private void twinly$setScreenAndShow(Screen screen, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			SessionManager.onBackgroundScreen(screen);
			ci.cancel();
		}
	}

	@Inject(method = "setCameraEntity", at = @At("HEAD"), cancellable = true)
	private void twinly$setCameraEntity(@Nullable Entity entity, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			this.cameraEntity = entity;
			ci.cancel();
		}
	}

	@Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", at = @At("HEAD"), cancellable = true)
	private void twinly$disconnect(Screen screen, boolean keepResourcePacks, boolean stopSound, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			// A background session must never tear down the world the player is looking at.
			ci.cancel();
			return;
		}
		SessionManager.onForegroundDisconnect();
	}

	@Inject(method = "clearClientLevel", at = @At("HEAD"), cancellable = true)
	private void twinly$clearClientLevel(Screen screen, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			// Server sent a background session back to configuration (e.g. proxy server switch).
			ClientPacketListener listener = this.getConnection();
			if (listener != null) listener.clearLevel();
			dev.twinly.session.ChunkDeferral.onNewWorld();
			this.gameMode = null;
			this.level = null;
			this.player = null;
			this.cameraEntity = null;
			ci.cancel();
		}
	}

	@Inject(method = "destroy", at = @At("HEAD"))
	private void twinly$destroy(CallbackInfo ci) {
		SessionManager.shutdown();
		PackReload.shutdown((Minecraft) (Object) this);
	}

	/**
	 * No reload while the game closes (leaving the server pops its packs): font loading on worker
	 * threads would race the FreeType shutdown. And none beside a Twinly background reload.
	 */
	@Inject(method = "reloadResourcePacks(ZLnet/minecraft/client/Minecraft$GameLoadCookie;)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"), cancellable = true)
	private void twinly$reloadResourcePacks(CallbackInfoReturnable<CompletableFuture<Void>> cir, @Local(argsOnly = true) boolean recovery) {
		if (!isRunning()) cir.setReturnValue(CompletableFuture.completedFuture(null));
		else if (!recovery && PackReload.busy()) cir.setReturnValue(PackReload.queueVanilla());
	}

	@Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;runAllTasks()V", shift = At.Shift.AFTER))
	private void twinly$packReload(boolean advance, CallbackInfo ci) {
		PackReload.frame((Minecraft) (Object) this);
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void twinly$tickBackground(CallbackInfo ci) {
		SessionManager.tickBackground();
	}
}
