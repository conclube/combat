package com.example.combat;

import com.example.combat.action.ActionBarGui;
import com.example.combat.action.BodyPartPickerDialog;
import com.example.combat.action.CombatActionHud;
import com.example.combat.action.CombatActionMenu;
import com.example.combat.action.CombatLogGui;
import com.example.combat.action.CombatTargetHoverController;
import com.example.combat.action.ConditionInspectorGui;
import com.example.combat.action.ParticipantsGui;
import com.example.combat.action.PunchReceiptGui;
import com.example.combat.command.ActionsCommand;
import com.example.combat.command.ChatPreviewCommand;
import com.example.combat.command.ChatWidthCommand;
import com.example.combat.command.CombatCommand;
import com.example.combat.command.ConditionCommands;
import com.example.combat.command.DiceRollAnimator;
import com.example.combat.command.DummyCommands;
import com.example.combat.command.EmoteCommand;
import com.example.combat.command.PackCommand;
import com.example.combat.command.PingCommand;
import com.example.combat.command.RollCommand;
import com.example.combat.command.StatsCommand;
import com.example.combat.condition.ConditionListener;
import com.example.combat.condition.ConditionManager;
import com.example.combat.condition.ConditionsHud;
import com.example.combat.condition.ConditionsMenu;
import com.example.combat.dummy.DummyManager;
import com.example.combat.pack.ActionBarContributor;
import com.example.combat.pack.BodyDollContributor;
import com.example.combat.pack.CombatLogGuiContributor;
import com.example.combat.pack.ConditionInspectorContributor;
import com.example.combat.pack.DiceHudContributor;
import com.example.combat.pack.DiceSoundContributor;
import com.example.combat.pack.FrozenHandShaderContributor;
import com.example.combat.pack.InvisibleBossBarContributor;
import com.example.combat.pack.ParticipantsGuiContributor;
import com.example.combat.pack.ReceiptGuiContributor;
import com.example.combat.pack.ResourcePackJoinListener;
import com.example.combat.pack.ResourcePackService;
import com.example.combat.pack.TurnQueueHudContributor;
import com.example.combat.session.CombatListener;
import com.example.combat.session.CombatManager;
import com.example.combat.stats.StatsManager;
import com.example.combat.stats.StatsMenu;
import com.example.combat.util.Xoroshiro128PlusPlus;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

public final class CombatPlugin extends JavaPlugin {

    private ResourcePackService resourcePackService;
    private StatsManager statsManager;
    private StatsMenu statsMenu;
    private DummyManager dummyManager;
    private CombatManager combatManager;
    private CombatActionMenu combatActionMenu;
    private BodyPartPickerDialog bodyPartPickerDialog;
    private PunchReceiptGui punchReceiptGui;
    private CombatLogGui combatLogGui;
    private ConditionInspectorGui conditionInspectorGui;
    private ActionBarGui actionBarGui;
    private CombatActionHud combatActionHud;
    private CombatTargetHoverController combatTargetHoverController;
    private ParticipantsGui participantsGui;
    private DiceRollAnimator diceRollAnimator;
    private Xoroshiro128PlusPlus diceRng;
    private ConditionManager conditionManager;
    private ConditionsMenu conditionsMenu;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        resourcePackService = new ResourcePackService(this);
        resourcePackService.addContributor(new InvisibleBossBarContributor());
        resourcePackService.addContributor(new TurnQueueHudContributor());
        resourcePackService.addContributor(new DiceHudContributor());
        resourcePackService.addContributor(new DiceSoundContributor());
        resourcePackService.addContributor(new ReceiptGuiContributor());
        resourcePackService.addContributor(new CombatLogGuiContributor());
        resourcePackService.addContributor(new ParticipantsGuiContributor());
        resourcePackService.addContributor(new ConditionInspectorContributor());
        resourcePackService.addContributor(new ActionBarContributor());
        resourcePackService.addContributor(new BodyDollContributor());
        resourcePackService.addContributor(new FrozenHandShaderContributor());
        resourcePackService.start();

        statsManager = new StatsManager(this);
        statsManager.load();
        statsMenu = new StatsMenu(statsManager);

        dummyManager = new DummyManager(this);
        dummyManager.addDummyRemovalListener(statsManager::removeDummyStats);

        ConditionsHud conditionsHud = new ConditionsHud();
        conditionManager = new ConditionManager(conditionsHud);
        conditionsMenu = new ConditionsMenu();
        dummyManager.addDummyRemovalListener(conditionManager::clearEntity);

        diceRollAnimator = new DiceRollAnimator(this);
        diceRng = Xoroshiro128PlusPlus.seededFromNanoTime();
        punchReceiptGui = new PunchReceiptGui(this);
        combatLogGui = new CombatLogGui(this);

        combatManager = new CombatManager(
            this,
            dummyManager,
            statsManager,
            conditionManager,
            diceRollAnimator,
            diceRng,
            punchReceiptGui
        );
        combatManager.start();
        dummyManager.setProfileUpdateListener(dummy -> {
            var session = combatManager.sessionOf(dummy.entityId());
            if (session != null) {
                session.refreshBossBar();
            }
        });
        bodyPartPickerDialog = new BodyPartPickerDialog();
        conditionInspectorGui = new ConditionInspectorGui(this, conditionManager);
        actionBarGui = new ActionBarGui(this);
        participantsGui = new ParticipantsGui(this, conditionManager, conditionInspectorGui, conditionsMenu);
        combatActionMenu = new CombatActionMenu(
            this,
            combatManager,
            bodyPartPickerDialog,
            combatLogGui,
            participantsGui,
            actionBarGui,
            conditionInspectorGui,
            conditionsMenu
        );
        combatActionHud = new CombatActionHud(this, combatActionMenu, actionBarGui, conditionInspectorGui);
        combatTargetHoverController = new CombatTargetHoverController(
            this,
            combatManager,
            combatActionMenu,
            actionBarGui,
            conditionInspectorGui
        );
        actionBarGui.setPassiveHudBridge(
            combatActionHud::takeAtomicHidePacket,
            combatActionHud::takeAtomicShowPacket
        );
        conditionInspectorGui.setPassiveHudBridge(
            combatActionHud::takeAtomicHidePacket,
            combatActionHud::takeAtomicShowPacket
        );
        actionBarGui.setStateChangeListener(viewer -> {
            combatActionHud.syncPlayer(viewer);
            combatTargetHoverController.onMenuStateChanged(viewer);
        });
        conditionInspectorGui.setStateChangeListener(viewer -> {
            combatActionHud.syncPlayer(viewer);
            combatTargetHoverController.onMenuStateChanged(viewer);
        });
        combatManager.setTurnQueueShownListener(player -> {
            conditionManager.reorderHudAfterTurnQueue(player);
            combatActionHud.syncAndReorderAfterTurnQueue(player);
        });

        var pluginManager = getServer().getPluginManager();
        pluginManager.registerEvents(new ResourcePackJoinListener(resourcePackService), this);
        pluginManager.registerEvents(new CombatListener(combatManager, dummyManager), this);
        pluginManager.registerEvents(new ConditionListener(conditionManager), this);
        pluginManager.registerEvents(punchReceiptGui, this);
        pluginManager.registerEvents(combatLogGui, this);
        pluginManager.registerEvents(conditionInspectorGui, this);
        pluginManager.registerEvents(actionBarGui, this);
        pluginManager.registerEvents(combatActionHud, this);
        pluginManager.registerEvents(combatTargetHoverController, this);
        pluginManager.registerEvents(participantsGui, this);
        pluginManager.registerEvents(bodyPartPickerDialog, this);

        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, commands -> {
            commands.registrar().register(PingCommand.create(), "Replies with Pong!");
            commands.registrar().register(RollCommand.create(diceRollAnimator, diceRng), "Roll a die with optional modifier, d20 difficulty (1-99), and advantage/disadvantage");
            commands.registrar().register(EmoteCommand.create(combatManager), "Send an emote message to nearby players");
            commands.registrar().register(ChatPreviewCommand.create(combatManager), "Open the 1:1 chat emote preview screen");
            commands.registrar().register(ChatWidthCommand.create(combatManager), "View or set your chat preview width (40-320px, matching Client Chat Settings)");
            commands.registrar().register(StatsCommand.create(statsManager, statsMenu), "View your combat stats");
            commands.registrar().register(ConditionCommands.viewConditions(this, conditionManager, conditionInspectorGui, actionBarGui, conditionsMenu, dummyManager), "Inspect active temporary conditions in 3D");
            commands.registrar().register(ConditionCommands.addCondition(conditionManager, dummyManager), "Add a temporary condition to a player or dummy");
            commands.registrar().register(ConditionCommands.removeCondition(conditionManager, dummyManager), "Remove a temporary condition from a player or dummy");
            commands.registrar().register(PackCommand.create(resourcePackService), "Manage or re-send the server resource pack");
            commands.registrar().register(CombatCommand.create(combatManager), "Manage active combat sessions");
            commands.registrar().register(ActionsCommand.create(combatActionMenu), "Open your combat actions menu");
            commands.registrar().register(DummyCommands.createDummy(dummyManager), "Spawn a combat dummy NPC");
            commands.registrar().register(DummyCommands.removeDummy(dummyManager, combatManager), "Remove a combat dummy NPC");
            commands.registrar().register(DummyCommands.dummyActions(dummyManager, combatManager, combatActionMenu), "Open the actions menu for a dummy in combat");
            commands.registrar().register(DummyCommands.teleportDummyHere(dummyManager, combatManager), "Teleport a combat dummy NPC to your location");
            commands.registrar().register(DummyCommands.dummyStats(dummyManager, combatManager, statsMenu), "View or configure stats for a combat dummy NPC");
        });
    }

    @Override
    public void onDisable() {
        if (combatTargetHoverController != null) {
            combatTargetHoverController.shutdown();
        }
        if (combatActionHud != null) {
            combatActionHud.shutdown();
        }
        if (actionBarGui != null) {
            actionBarGui.shutdown();
        }
        if (conditionInspectorGui != null) {
            conditionInspectorGui.shutdown();
        }
        if (diceRollAnimator != null) {
            diceRollAnimator.cancelAll();
        }
        if (conditionManager != null) {
            conditionManager.shutdown();
        }
        if (combatManager != null) {
            combatManager.shutdown();
        }
        if (dummyManager != null) {
            dummyManager.shutdown();
        }
        if (statsManager != null) {
            statsManager.save();
        }
        if (resourcePackService != null) {
            resourcePackService.stop();
        }
    }

    public @NotNull ResourcePackService resourcePackService() {
        return resourcePackService;
    }

    public @NotNull StatsManager statsManager() {
        return statsManager;
    }

    public @NotNull DummyManager dummyManager() {
        return dummyManager;
    }

    public @NotNull CombatManager combatManager() {
        return combatManager;
    }

    public @NotNull ConditionManager conditionManager() {
        return conditionManager;
    }
}
