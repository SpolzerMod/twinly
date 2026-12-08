package dev.twinly.mixin;

import dev.twinly.session.SessionManager;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The renderer only ever shows the active world. Chunk/block updates of background worlds
 * must not mark its sections dirty; switching sessions rebuilds everything anyway.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
	@Inject(method = {"blockChanged", "setBlocksDirty", "setBlockDirty", "setSectionDirtyWithNeighbors", "setSectionRangeDirty",
		"destroyBlockProgress", "onChunkReadyToRender"}, at = @At("HEAD"), cancellable = true)
	private void twinly$ignoreBackground(CallbackInfo ci) {
		if (SessionManager.inBackground()) ci.cancel();
	}
}
