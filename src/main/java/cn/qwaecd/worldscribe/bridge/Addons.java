package cn.qwaecd.worldscribe.bridge;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.AuditAddon;
import cn.qwaecd.worldscribe.api.neoforge.BlockResolver;
import cn.qwaecd.worldscribe.core.AuditEngine;
import cn.qwaecd.worldscribe.core.Registry;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.InterModComms;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.InterModEnqueueEvent;
import org.slf4j.Logger;

import java.util.*;
import java.util.function.Consumer;

import static cn.qwaecd.worldscribe.WorldScribe.MODID;

/** IMC is a declaration transport only. Server sessions never travel over IMC. */
public final class Addons {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String METHOD = "worldscribe:declare_v1";
    private static volatile boolean collected;
    private final List<Declarations> accepted;
    private final Map<String, BlockResolver> resolvers = new TreeMap<>();

    private Addons(List<Declarations> accepted) {
        this.accepted = List.copyOf(accepted);
        accepted.forEach(addon -> resolvers.putAll(addon.resolvers));
    }

    public static AuditAddon attach(IEventBus bus, ModContainer self) {
        String id = self.getModId();
        if (collected || self.getEventBus() != bus || MODID.equals(id)
                || ModList.get().getModContainerById(id).orElseThrow() != self) {
            throw new IllegalStateException("Invalid or late WorldScribe attachment by " + id);
        }
        var addon = new Declarations(id);
        bus.addListener((InterModEnqueueEvent event) -> {
            addon.seal();
            if (!InterModComms.sendTo(id, MODID, METHOD, () -> addon)) {
                LOG.error("WorldScribe missing. Cannot register {}", id);
            }
        });
        return addon;
    }

    public static Addons collect(Registry types) {
        collected = true;
        List<Declarations> received = new ArrayList<>();
        InterModComms.getMessages(MODID, METHOD::equals).forEach(message -> {
            String sender = message.senderModId();
            try {
                if (!(message.messageSupplier().get() instanceof Declarations addon)
                        || !addon.producer.equals(sender) || !ModList.get().isLoaded(sender) || MODID.equals(sender)) {
                    throw new IllegalArgumentException("Sender does not match the installed addon");
                }
                received.add(addon);
            } catch (RuntimeException | LinkageError failure) {
                LOG.error("Rejected WorldScribe IMC from {}", sender, failure);
            }
        });
        return register(types, received);
    }

    static Addons register(Registry types, List<Declarations> received) {
        var byId = new TreeMap<String, List<Declarations>>();
        received.forEach(a -> byId.computeIfAbsent(a.producer, ignored -> new ArrayList<>()).add(a));
        var valid = new ArrayList<Declarations>();
        byId.forEach((id, declarations) -> {
            try {
                if (declarations.size() != 1) {
                    throw new IllegalArgumentException("Multiple attachments from " + id + ": "
                            + declarations.stream().flatMap(d -> d.types.stream()).map(TypeDef::key).toList());
                }
                var addon = declarations.getFirst();
                addon.validate();
                // Namespaces are exclusive. Validate the whole owner before publishing any definitions.
                var probe = new Registry();
                for (var type : addon.types) probe.define(id, type);
                for (var type : addon.types) types.define(id, type);
                valid.add(addon);
            } catch (RuntimeException failure) {
                LOG.error("Rejected WorldScribe declarations from {}: {}", id, failure.getMessage());
            }
        });
        // Resolve grants only after all owners are known, independent of IMC delivery order.
        valid.removeIf(addon -> {
            try {
                for (var ref : addon.uses) types.use(addon.producer, ref.key(), ref.revision());
                return false;
            } catch (IllegalArgumentException failure) {
                LOG.error("Disabled WorldScribe bindings for {}: {}", addon.producer, failure.getMessage());
                return true;
            }
        });
        types.freeze();
        LOG.info("WorldScribe registered addons {}", valid.stream().map(a -> a.producer).toList());
        return new Addons(valid);
    }

    public Locations locations(Set<String> required, boolean sample) {
        return new Locations(resolvers, required, sample);
    }

    public Bindings bind(MinecraftServer server, AuditEngine engine) {
        return new Bindings(server, engine, accepted);
    }

    public static final class Bindings {
        private final Map<Declarations, AuditAddon.Session> sessions = new LinkedHashMap<>();
        private final Map<TypeRef, AuditWriter> writers = new HashMap<>();

        private Bindings(MinecraftServer server, AuditEngine engine, List<Declarations> addons) {
            for (var addon : addons) {
                var session = new AuditAddon.Session(server, engine.session(addon.producer));
                sessions.put(addon, session);
                for (var type : addon.types) {
                    writers.put(new TypeRef(type.key(), type.revision()), session.audit().bind(type));
                }
            }
        }

        AuditWriter writer(Declarations addon, TypeRef type) {
            return sessions.containsKey(addon) ? writers.get(type) : null;
        }

        public void ready() { sessions.forEach((a, s) -> notify(a, s, a.ready)); }
        public void closing() { sessions.forEach((a, s) -> notify(a, s, a.closing)); }

        private static void notify(Declarations addon, AuditAddon.Session session,
                                   List<Consumer<AuditAddon.Session>> observers) {
            for (var observer : observers) {
                try {
                    observer.accept(session);
                } catch (RuntimeException | LinkageError failure) {
                    LOG.error("WorldScribe session callback failed for {}", addon.producer, failure);
                }
            }
        }
    }
}
