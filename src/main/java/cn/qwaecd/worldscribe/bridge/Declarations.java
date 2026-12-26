package cn.qwaecd.worldscribe.bridge;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.*;
import cn.qwaecd.worldscribe.bootstrap.ServerAudits;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

/** One local, load-time declaration set. Nothing in a setting handle is bound to a save. */
final class Declarations implements AuditAddon {
    final String producer;
    final List<TypeDef> types = new ArrayList<>();
    final Set<TypeRef> uses = new LinkedHashSet<>();
    final Map<String, BlockResolver> resolvers = new TreeMap<>();
    final List<Consumer<Session>> ready = new ArrayList<>();
    final List<Consumer<Session>> closing = new ArrayList<>();
    private boolean sealed;
    private String conflict;

    Declarations(String producer) { this.producer = producer; }

    synchronized void seal() { sealed = true; }

    synchronized void validate() {
        if (!sealed) throw new IllegalStateException("Declarations still open");
        if (conflict != null) throw new IllegalArgumentException(conflict);
    }

    private void checkOpen() {
        if (sealed) throw new IllegalStateException("Declarations frozen for " + producer);
    }

    @Override public synchronized TypeRef define(TypeDef type) {
        checkOpen();
        types.add(Objects.requireNonNull(type));
        return new TypeRef(type.key(), type.revision());
    }

    @Override public synchronized TypeRef use(String key, int revision) {
        checkOpen();
        var ref = new TypeRef(key, revision);
        uses.add(ref);
        return ref;
    }

    @Override public synchronized void registerResolver(String scheme, BlockResolver resolver) {
        checkOpen();
        if (!scheme.startsWith(producer + ":") || !scheme.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                || resolvers.putIfAbsent(scheme, Objects.requireNonNull(resolver)) != null) {
            conflict = "Duplicate or invalid resolver " + scheme + " for " + producer;
        }
    }

    @Override public synchronized void onReady(Consumer<Session> callback) {
        checkOpen();
        ready.add(Objects.requireNonNull(callback));
    }

    @Override public synchronized void onClosing(Consumer<Session> callback) {
        checkOpen();
        closing.add(Objects.requireNonNull(callback));
    }

    @Override public synchronized Settings forMod(String source) {
        checkOpen();
        if (!source.matches("[a-z0-9_.-]+")) throw new IllegalArgumentException("Invalid source mod");
        return new Settings() {
            @Override public BlockSetting<Integer> intSetting(String key, String name, String unit) {
                return setting(source, key, name, unit, n -> Value.of(n.longValue()));
            }

            @Override public BlockSetting<Boolean> booleanSetting(String key, String name) {
                return setting(source, key, name, null, Value::of);
            }

            @Override public BlockSetting<String> keySetting(String key, String name) {
                return setting(source, key, name, null, text -> new Value(Value.Kind.KEY, text));
            }
        };
    }

    private <T> BlockSetting<T> setting(String source, String key, String name, String unit,
                                        Function<T, Value> encode) {
        var type = define(new TypeDef(key, 1, name, List.of("worldscribe:block_setting"), unit));
        return (player, level, pos, before, after, receipt) -> {
            if (player instanceof FakePlayer) return new Admission.Rejected(Admission.Reason.FAKE_PLAYER);
            if (before == null || after == null) return new Admission.Rejected(Admission.Reason.INVALID);
            if (before.equals(after)) return new Admission.Unchanged();
            if (player == null || level == null || pos == null || !level.getServer().isSameThread()
                    || player.serverLevel() != level || player.hasDisconnected()
                    || level.getServer().getPlayerList().getPlayer(player.getUUID()) != player
                    || !level.isLoaded(pos)) return new Admission.Rejected(Admission.Reason.INVALID);

            var service = ServerAudits.current(level.getServer());
            var writer = service == null ? null : service.addons().writer(this, type);
            if (writer == null) return new Admission.Rejected(Admission.Reason.CLOSED);
            var block = level.getBlockState(pos);
            if (block.isAir()) return new Admission.Rejected(Admission.Reason.INVALID);
            BlockLocation location;
            try {
                location = service.locations().capture(level, pos);
            } catch (BlockLocation.Unresolved missing) {
                return new Admission.Rejected(Admission.Reason.UNRESOLVED);
            }
            var model = BuiltInRegistries.BLOCK.getKey(block.getBlock()).toString();
            var target = Target.of(Ref.block(location.primary(), model), key);
            var draft = Draft.at(UUID.randomUUID().toString(), Instant.now()).sourceMod(source)
                    .executor(Ref.player(player.getUUID().toString()), Evidence.DIRECT)
                    .add(Fact.state(target, encode.apply(before), encode.apply(after), Basis.BEFORE_AFTER)
                            .withWorldSample(location.worldSample()));
            return writer.trySubmit(draft, receipt);
        };
    }
}
