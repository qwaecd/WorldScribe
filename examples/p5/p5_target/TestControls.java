package example.target;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Disposable server fixture. No WorldScribe classes. Restrict changes to the test platform. */
@Mod("p5_target")
public final class TestControls {
    public TestControls() {
        NeoForge.EVENT_BUS.addListener(this::use);
    }

    public static final class Applied extends Event {
        public final ServerPlayer player;
        public final BlockPos pos;
        public final BlockState before, after;

        Applied(ServerPlayer player, BlockPos pos, BlockState before, BlockState after) {
            this.player = player;
            this.pos = pos.immutable();
            this.before = before;
            this.after = after;
        }
    }

    public static final class Moved extends Event {
        public final ServerLevel level;
        public final BlockPos machine;
        public final int actual;

        Moved(ServerLevel level, BlockPos machine, int actual) {
            this.level = level;
            this.machine = machine.immutable();
            this.actual = actual;
        }
    }

    private void use(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getHand() != InteractionHand.MAIN_HAND
                || !player.getMainHandItem().isEmpty() || player.isSpectator()) return;
        var level = player.serverLevel();
        var pos = event.getPos();
        if (pos.getY() != 64 || Math.abs(pos.getX()) > 16 || Math.abs(pos.getZ()) > 16) return;
        var old = level.getBlockState(pos);
        if (!old.is(Blocks.NOTE_BLOCK) && !old.is(Blocks.LEVER) && !old.is(Blocks.COMPARATOR)
                && !old.is(Blocks.DIAMOND_BLOCK) && !old.is(Blocks.COPPER_BLOCK)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (old.is(Blocks.COPPER_BLOCK)) {
            move(level, pos);
            return;
        }
        if (old.is(Blocks.DIAMOND_BLOCK)) {
            pos = pos.east();
            old = level.getBlockState(pos);
            if (!old.is(Blocks.STONE) || !level.destroyBlock(pos, false)) return;
        } else {
            var next = old.is(Blocks.NOTE_BLOCK) ? old.cycle(BlockStateProperties.NOTE)
                    : old.is(Blocks.LEVER) ? old.cycle(BlockStateProperties.POWERED)
                    : old.cycle(BlockStateProperties.MODE_COMPARATOR);
            if (!level.setBlockAndUpdate(pos, next)) return;
        }
        var actual = level.getBlockState(pos);
        if (!actual.equals(old)) NeoForge.EVENT_BUS.post(new Applied(player, pos, old, actual));
    }

    private static void move(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos.east()) instanceof BarrelBlockEntity from)
                || !(level.getBlockEntity(pos.east(2)) instanceof BarrelBlockEntity to)
                || !from.getItem(0).is(net.minecraft.world.item.Items.IRON_INGOT)
                || !to.getItem(0).isEmpty()) return;
        int before = from.getItem(0).getCount();
        var moved = from.removeItem(0, 64);
        to.setItem(0, moved);
        from.setChanged();
        to.setChanged();
        int removed = before - from.getItem(0).getCount();
        if (removed > 0 && to.getItem(0).getCount() == removed) {
            NeoForge.EVENT_BUS.post(new Moved(level, pos, removed));
        }
    }
}
