package fixture;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Deliberately has no dependency on WorldScribe or access to audit records. */
@Mod("worldscribe_fixture")
public final class BlockFixture {
    private ServerPlayer actor;
    private int canceled;
    private boolean nested;

    public BlockFixture() {
        NeoForge.EVENT_BUS.addListener(this::commands);
        NeoForge.EVENT_BUS.addListener(this::placeEvent);
        NeoForge.EVENT_BUS.addListener(this::breakEvent);
    }

    private void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("wsfixture")
                .requires(src -> src.hasPermission(4) && src.getEntity() == null)
                .then(Commands.argument("player", EntityArgument.player()).executes(ctx ->
                        run(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))));
        // Dispatch as the connected player and invalidate access before the next server task.
        for (String action : new String[]{"revoke", "disconnect"}) {
            event.getDispatcher().register(Commands.literal("wsgate")
                    .requires(src -> src.hasPermission(4) && src.getEntity() == null)
                    .then(Commands.literal(action).then(Commands.argument("player", EntityArgument.player())
                            .executes(ctx -> {
                                ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
                                int accepted = event.getDispatcher().execute("worldscribe recent limit=1",
                                        target.createCommandSourceStack());
                                check(accepted == 1, "query not scheduled");
                                if (action.equals("revoke")) {
                                    ctx.getSource().getServer().getPlayerList().deop(target.getGameProfile());
                                } else {
                                    target.connection.disconnect(Component.literal("Test disconnect during lookup"));
                                }
                                ctx.getSource().sendSuccess(() -> Component.literal(
                                        "WS_GATE query scheduled before " + action), false);
                                return 1;
                            }))));
        }
    }

    private static BlockPos at(int x) {
        return new BlockPos(x, 65, 3);
    }

    private void placeEvent(BlockEvent.EntityPlaceEvent event) {
        if (actor == null || event.getEntity() != actor) return;
        BlockPos pos = event.getPos();
        if (pos.equals(at(9))) nested = actor.gameMode.destroyBlock(at(10));
        if (pos.equals(at(1)) || pos.equals(at(8)) || pos.equals(at(9))) {
            event.setCanceled(true);
            canceled++;
        }
    }

    private void breakEvent(BlockEvent.BreakEvent event) {
        if (actor != null && event.getPlayer() == actor && event.getPos().equals(at(2))) {
            event.setCanceled(true);
            canceled++;
        }
    }

    private InteractionResult place(int x, Item item) {
        var hand = InteractionHand.MAIN_HAND;
        actor.setItemInHand(hand, new ItemStack(item));
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(at(x)), Direction.UP, at(x).below(), false);
        return actor.gameMode.useItemOn(actor, actor.serverLevel(), actor.getMainHandItem(), hand, hit);
    }

    private void roundTrip(int x, Item item, Block block) {
        check(place(x, item).consumesAction() && actor.serverLevel().getBlockState(at(x)).is(block), "place " + x);
        check(actor.gameMode.destroyBlock(at(x)) && actor.serverLevel().isEmptyBlock(at(x)), "break " + x);
    }

    private static void check(boolean success, String step) {
        if (!success) throw new IllegalStateException("WS_FIXTURE FAIL " + step);
    }

    private int run(CommandSourceStack source, ServerPlayer player) {
        var mode = player.gameMode.getGameModeForPlayer();
        var hand = player.getMainHandItem();
        ServerLevel level = player.serverLevel();
        int tick = level.getServer().getTickCount();
        actor = player;
        canceled = 0;
        nested = false;
        try {
            for (int x = 1; x <= 10; x++) {
                level.setBlockAndUpdate(at(x).above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(at(x), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(at(x).below(), Blocks.STONE.defaultBlockState());
            }
            for (int x : new int[]{2, 3, 10}) level.setBlockAndUpdate(at(x), Blocks.STONE.defaultBlockState());
            player.setGameMode(GameType.SURVIVAL);
            check(player.gameMode.isSurvival(), "survival");
            check(place(1, Items.STONE) == InteractionResult.FAIL && level.isEmptyBlock(at(1)), "cancel place");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            check(!player.gameMode.destroyBlock(at(2)) && level.getBlockState(at(2)).is(Blocks.STONE), "cancel break");

            // Permission probes can call event hooks without changing the world.
            var original = level.getBlockState(at(3));
            for (int i = 0; i < 2; i++) {
                CommonHooks.fireBlockBreak(level, GameType.SURVIVAL, player, at(3), original);
                EventHooks.onBlockPlace(player, BlockSnapshot.create(level.dimension(), level, at(3)), Direction.UP);
            }
            check(level.getBlockState(at(3)) == original, "probe");

            // Water's replacement is the same water. Level.removeBlock fails while destroyBlock returns true.
            level.setBlockAndUpdate(at(4), Blocks.WATER.defaultBlockState());
            check(!level.removeBlock(at(4), false), "no-op water control");
            check(player.gameMode.destroyBlock(at(4)) && level.getBlockState(at(4)).is(Blocks.WATER), "failed removal");
            level.setBlockAndUpdate(at(4), Blocks.AIR.defaultBlockState());

            roundTrip(5, Items.STONE, Blocks.STONE);
            player.setGameMode(GameType.CREATIVE);
            check(player.gameMode.isCreative(), "creative");
            roundTrip(6, Items.GLASS, Blocks.GLASS);
            check(place(7, Items.OAK_DOOR).consumesAction() && level.getBlockState(at(7)).is(Blocks.OAK_DOOR)
                    && level.getBlockState(at(7).above()).is(Blocks.OAK_DOOR), "two-cell door");
            check(place(8, Items.OAK_DOOR) == InteractionResult.FAIL && level.isEmptyBlock(at(8))
                    && level.isEmptyBlock(at(8).above()), "cancel door");
            check(place(9, Items.STONE) == InteractionResult.FAIL && level.isEmptyBlock(at(9))
                    && nested && level.isEmptyBlock(at(10)), "nested break");
            check(canceled == 4 && level.getServer().getTickCount() == tick, "event count and tick");
            source.sendSuccess(() -> Component.literal("WS_FIXTURE PASS tick=" + tick
                    + " canceled=4 expectedEvents=6 expectedFacts=7"), false);
            return 1;
        } catch (RuntimeException failure) {
            source.sendFailure(Component.literal(failure.toString()));
            return 0;
        } finally {
            actor = null;
            player.setItemInHand(InteractionHand.MAIN_HAND, hand);
            player.setGameMode(mode);
        }
    }
}
