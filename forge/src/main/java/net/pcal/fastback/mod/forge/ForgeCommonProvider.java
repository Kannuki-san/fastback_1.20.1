package net.pcal.fastback.mod.forge;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.level.LevelInfo;
import net.minecraft.world.level.storage.LevelStorage;
import net.minecraft.world.level.storage.LevelSummary;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.event.lifecycle.FMLDedicatedServerSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.pcal.fastback.logging.SystemLogger;
import net.pcal.fastback.logging.UserMessage;
import net.pcal.fastback.mod.AutosaveTickGate;
import net.pcal.fastback.mod.LifecycleListener;
import net.pcal.fastback.mod.MinecraftProvider;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static java.util.Objects.requireNonNull;
import static net.pcal.fastback.commands.Commands.createBackupCommand;
import static net.pcal.fastback.logging.SystemLogger.syslog;
import static net.pcal.fastback.mod.MinecraftProvider.messageToText;

/**
 * @author pcal
 * @since 0.16.0
 */
class ForgeCommonProvider implements MinecraftProvider {

    static final String MOD_ID = "fastback";
    private MinecraftServer logicalServer;
    private LifecycleListener lifecycleListener = null;
    private Runnable autoSaveListener;
    private final AutosaveTickGate autosaveGate = new AutosaveTickGate();
    private boolean autosaveEventsEnabled;
    private boolean isWorldSaveEnabled;

    ForgeCommonProvider() {
        final IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        modEventBus.addListener(this::onDedicatedServerStartupEvent);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStartupEvent);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStoppingEvent);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommandEvent);
        MinecraftForge.EVENT_BUS.addListener(this::onLevelSaveEvent);
        MinecraftForge.EVENT_BUS.addListener(this::onServerTickEvent);
    }


    // ======================================================================
    // Forge Event handlers

    private void onDedicatedServerStartupEvent(FMLDedicatedServerSetupEvent event) {
        this.onInitialize();
    }

    private void onServerStartupEvent(ServerStartedEvent event) {
        this.logicalServer = event.getServer();
        requireNonNull(this.lifecycleListener).onWorldStart();
        autosaveGate.reset();
        autosaveEventsEnabled = true;
    }

    private void onServerStoppingEvent(ServerStoppingEvent event) {
        autosaveEventsEnabled = false;
        autosaveGate.reset();
        requireNonNull(this.lifecycleListener).onWorldStop();
        this.logicalServer = null;
    }

    private void onRegisterCommandEvent(RegisterCommandsEvent event) {
        final CommandDispatcher<ServerCommandSource> commandDispatcher = event.getDispatcher();
        final LiteralArgumentBuilder<ServerCommandSource> backupCommand =
                createBackupCommand(permName -> x -> true);
        commandDispatcher.register(backupCommand);
    }

    // LevelEvent.Save is per dimension, and can also fire on manual saves.
    // Observe the vanilla autosave tick and notify once, after the entire server tick finishes.
    private void onLevelSaveEvent(LevelEvent.Save event) {
        if (!autosaveEventsEnabled || logicalServer == null || !logicalServer.isOnThread()) return;
        if (event.getLevel() instanceof ServerWorld world && world.getServer() == logicalServer
                && !world.savingDisabled) {
            autosaveGate.recordSave(logicalServer.getTicks());
        }
    }

    private void onServerTickEvent(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !autosaveEventsEnabled
                || logicalServer == null || event.getServer() != logicalServer) return;
        if (autosaveGate.finishTick(logicalServer.getTicks())) {
            onAutoSaveComplete();
        }
    }

    // ======================================================================
    // Protected

    /**
     * This is the key initialization routine.  Registers the logger, the frameworkprovider and the commands
     * where the rest of the mod can get at them.
     */
    void onInitialize() {
        SystemLogger.Singleton.register(new Slf4jSystemLogger(LoggerFactory.getLogger(MOD_ID)));
        this.lifecycleListener = MinecraftProvider.register(this);
        syslog().debug("registered backup command");
        this.lifecycleListener.onInitialize();
        SshHacks.ensureSshSessionFactoryIsAvailable();
        syslog().info("Fastback initialized");
        syslog().warn("------------------------------------------------------------------------------------");
        syslog().warn("Thanks for trying the new Forge version of Fastback.  For help, go to:");
        syslog().warn("https://pcal43.github.io/fastback/");
        syslog().warn("Please note that this is an alpha release.  A list of known issues is available here:");
        syslog().warn("https://github.com/pcal43/fastback/issues?q=is%3Aissue+is%3Aopen+label%3Aforge");
        syslog().warn("------------------------------------------------------------------------------------");
    }


    // ======================================================================
    // Fastback MinecraftProvider implementation

    @Override
    public boolean isClient() {
        return false;
    }

    @Override
    public void setHudText(UserMessage userMessage) {
    }

    @Override
    public void clearHudText() {
    }

    @Override
    public void setMessageScreenText(UserMessage userMessage) {
    }

    void renderOverlayText(DrawContext drawContext) {
    }

    @Override
    public String getModVersion() {
        return ModList.get().getModContainerById(MOD_ID)
                .map(container -> container.getModInfo().getVersion().toString())
                .orElse("unknown");
    }

    void onAutoSaveComplete() {
        syslog().debug("Forge autosave completed");
        if (this.autoSaveListener != null) {
            this.autoSaveListener.run();
        }
    }

    @Override
    public Path getWorldDirectory() {
        if (this.logicalServer == null) throw new IllegalStateException("minecraftServer is null");
        final LevelStorage.Session session = logicalServer.session;
        Path out = session.getWorldDir().toAbsolutePath().normalize();
        return out;
    }

    @Override
    public void setWorldSaveEnabled(boolean enabled) {
        for (ServerWorld world : logicalServer.getWorlds()) {
            world.savingDisabled = !enabled;
        }
    }

    @Override
    public void saveWorld() {
        if (this.logicalServer == null) throw new IllegalStateException();
        this.logicalServer.saveAll(false, true, true); // suppressLogs, flush, force
    }

    @Override
    public void sendBroadcast(UserMessage userMessage) {
        if (this.logicalServer != null && this.logicalServer.isDedicated()) {
            logicalServer.getPlayerManager().broadcast(messageToText(userMessage), false);
        }
    }

    @Override
    public void setAutoSaveListener(Runnable runnable) {
        this.autoSaveListener = requireNonNull(runnable);
    }

    @Override
    public Path getSavesDir() {
        if (this.isClient()) {
            return logicalServer.getRunDirectory().toPath().resolve("saves");
        } else {
            return null;
        }
    }

    @Override
    public String getWorldName() {
        final LevelSummary ls = this.logicalServer.session.getLevelSummary();
        if (ls == null) return null;
        final LevelInfo li = ls.getLevelInfo();
        if (li == null) return null;
        return li.getLevelName();
    }

    /**
     * Add extra properties that will be stored in .fastback/backup.properties.
     */
    @Override
    public void addBackupProperties(Map<String, String> props) {
        props.put("fastback-version", this.getModVersion());
        if (this.logicalServer != null) {
            props.put("minecraft-version", logicalServer.getVersion());
            props.put("minecraft-game-mode", String.valueOf(logicalServer.getSaveProperties().getGameMode()));
            props.put("minecraft-level-name", logicalServer.getSaveProperties().getLevelName());
        }
    }

    /**
     * @return paths to the files and directories that should be backed up when config-backup is enabled.
     */
    @Override
    public Collection<Path> getModsBackupPaths() {
        final List<Path> out = new ArrayList<>();
        /**
         final FabricLoader fl = FabricLoader.getInstance();
         final Path gameDir = fl.getGameDir();
         out.add(gameDir.resolve("options.txt´"));
         out.add(gameDir.resolve("mods"));
         out.add(gameDir.resolve("config"));
         out.add(gameDir.resolve("resourcepacks"));
         **/
        return out;
    }

}
