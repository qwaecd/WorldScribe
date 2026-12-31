package p6game;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

/** Dedicated test server only. Workload depends on physical world state, never audit receipts. */
@Mod("p6game")
public final class GameProbe {
    private final List<BlockPos> lanes = new ArrayList<>();
    private final List<BlockPos> drills = new ArrayList<>();
    private final List<String> samples = new ArrayList<>();
    private ServerSubLevel ship;
    private int tick = -1, broken, transfers;
    private boolean audit;
    private long previousWork, previousStart;
    private final java.lang.management.MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
    private final List<java.lang.management.GarbageCollectorMXBean> gc = ManagementFactory.getGarbageCollectorMXBeans();

    public GameProbe() {
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> {
            var command = Commands.literal("p6game").requires(s -> s.hasPermission(4));
            for (String op : List.of("setup", "start", "check")) {
                command.then(Commands.literal(op).executes(ctx -> {
                    var server = ctx.getSource().getServer();
                    try {
                        require(isTest(server), "Only isolated ws-p6c-* worlds with just Dev online");
                        String result = switch (op) {
                            case "setup" -> setup(server.overworld());
                            case "start" -> {
                                require(tick == -1 && lanes.size() == 250 && drills.size() == 16, "not ready");
                                check(server.overworld());
                                tick = 0;
                                yield "started";
                            }
                            default -> check(server.overworld());
                        };
                        ctx.getSource().sendSuccess(() -> Component.literal(result), false);
                        return 1;
                    } catch (Exception ex) {
                        ex.printStackTrace();
                        ctx.getSource().sendFailure(Component.literal(ex.toString()));
                        return 0;
                    }
                }));
            }
            e.getDispatcher().register(command);
        });
        // Vanilla tallies MSPT before Post. Drive work in Pre so it is inside the timed section.
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Pre e) -> {
            if (tick < 0) return;
            try {
                require(isTest(e.getServer()), "world or player changed");
                step(e.getServer());
            } catch (Exception ex) {
                tick = -2;
                ex.printStackTrace();
            }
        });
    }

    private static boolean isTest(MinecraftServer server) {
        return server.isDedicatedServer() && server.getWorldPath(LevelResource.ROOT).toAbsolutePath()
                .normalize().getFileName().toString().startsWith("ws-p6c-") && server.getPlayerCount() == 1
                && server.getPlayerList().getPlayerByName("Dev") != null;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }

    private static BlockPos cell(int i) {
        return i < 200 ? new BlockPos(8 + i % 20, -60, 8 + i / 20)
                : new BlockPos(8 + i % 10, -59, 24 + (i - 200) / 10);
    }

    private String setup(ServerLevel level) {
        require(lanes.isEmpty(), "already set up");
        audit = ModList.get().isLoaded("worldscribe");
        var cells = new ArrayList<BlockPos>();
        for (int i = 0; i < 250; i++) {
            var p = cell(i);
            require(level.isLoaded(p) && level.isEmptyBlock(p) && level.isEmptyBlock(p.above()), "occupied " + p);
            level.setBlockAndUpdate(p, Blocks.DROPPER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
            level.setBlockAndUpdate(p.above(), Blocks.BARREL.defaultBlockState());
            if (i >= 200) {
                cells.add(p);
                cells.add(p.above());
            }
        }
        ship = SubLevelAssemblyHelper.assembleBlocks(level, cell(200), cells, BoundingBox3i.from(cells));
        require(ship != null && !ship.isRemoved(), "assembly failed");
        var center = ship.getPlot().getCenterBlock();
        for (int i = 0; i < 250; i++) {
            var p = i < 200 ? cell(i) : center.offset(cell(i).subtract(cell(200)));
            require(level.getBlockState(p).is(Blocks.DROPPER), "no dropper " + p);
            var source = (Container)level.getBlockEntity(p);
            for (int slot = 0; slot < 6; slot++) source.setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
            lanes.add(p);
        }
        for (int i = 0; i < 16; i++) {
            var motor = new BlockPos(8 + i, -60, 20);
            level.setBlockAndUpdate(motor, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:creative_motor")).defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
            level.setBlockAndUpdate(motor.above(), BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:mechanical_drill")).defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
            drills.add(motor.above(2));
        }
        return "audit=" + audit + " ship=" + ship.getUniqueId() + " center=" + center + " " + check(level);
    }

    private String check(ServerLevel level) {
        require(ship != null && !ship.isRemoved(), "ship missing");
        int moved = 0;
        for (BlockPos p : lanes) {
            var source = (Container)level.getBlockEntity(p);
            var sink = (Container)level.getBlockEntity(p.above());
            int received = sink.countItem(Items.COBBLESTONE);
            require(source.countItem(Items.COBBLESTONE) + received == 384, "stock mismatch " + p);
            moved += received;
        }
        require(moved == transfers, "expected " + transfers + " actual " + moved);
        return "tick=" + tick + " stock=" + moved + " broken=" + broken + " pose=" + ship.logicalPose().position();
    }

    private void step(MinecraftServer server) {
        var level = server.overworld();
        long now = System.nanoTime();
        if (tick > 0) {
            long[] times = server.getTickTimesNanos();
            long mspt = times[(server.getTickCount() - 1) % times.length];
            samples.add("T " + (tick - 1) + " " + mspt + " " + previousWork + " " + (now - previousStart)
                    + " " + memory.getHeapMemoryUsage().getUsed() + " "
                    + gc.stream().mapToLong(b -> b.getCollectionCount()).sum() + " "
                    + gc.stream().mapToLong(b -> b.getCollectionTime()).sum());
        }
        previousStart = now;
        Metrics.begin(tick, now);
        if (tick % 20 == 0) {
            String status = audit ? Queries.status(server) : "baseline";
            samples.add("S " + tick + " " + transfers + " " + broken + " " + status);
        }
        if (tick >= 940) {
            tick = -2;
            samples.forEach(s -> System.out.println("P6 " + s));
            if (audit) Queries.dump();
            System.out.println("P6 END " + check(level));
            return;
        }
        for (var p : drills) {
            if (level.isEmptyBlock(p)) {
                if (tick > 0) {
                    // Refill only once per observed break, including the last one after load stops.
                    if (outstanding.remove(p)) broken++;
                }
                if (tick < 900) {
                    level.setBlockAndUpdate(p, Blocks.GLASS.defaultBlockState());
                    outstanding.add(p);
                }
            }
        }
        long begin = System.nanoTime();
        if (tick < 900) {
            for (int i = tick < 700 ? tick % 5 : 0; i < lanes.size(); i += tick < 700 ? 5 : 1) {
                var p = lanes.get(i);
                level.getBlockState(p).tick(level, p, level.random);
                transfers++;
            }
        }
        previousWork = System.nanoTime() - begin;
        if (audit && tick >= 100 && tick < 900 && tick % 5 == 0)
            Queries.run(server, tick, ship.getUniqueId().toString());
        tick++;
    }

    private final java.util.Set<BlockPos> outstanding = new java.util.HashSet<>();
}
