package dev.g1ee.hearthandheritage.mixin;

import dev.g1ee.hearthandheritage.heritage.artifice.ArtificeServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A chunk leaving full status (what Fabric's FULL_CHUNK_STATUS_CHANGE reported as INACCESSIBLE):
 * the line abilities restore their temporary blocks in it.
 */
@Mixin(ChunkMap.class)
abstract class ChunkMapMixin {
	@Shadow
	@Final
	ServerLevel level;

	@Inject(method = "onFullChunkStatusChange", at = @At("HEAD"))
	private void hh$onFullChunkStatusChange(ChunkPos pos, FullChunkStatus status, CallbackInfo ci) {
		if (status != FullChunkStatus.INACCESSIBLE) {
			return;
		}
		ChunkHolder holder = ((ChunkMap) (Object) this).getVisibleChunkIfPresent(pos.pack());
		if (holder != null && holder.getLatestChunk() instanceof LevelChunk chunk) {
			ArtificeServer.onChunkInaccessible(this.level, chunk);
		}
	}
}
