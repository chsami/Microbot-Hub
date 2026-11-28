package net.runelite.client.plugins.microbot.cluesolver;

import com.google.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.plugins.cluescrolls.ClueScrollPlugin;
import net.runelite.client.plugins.cluescrolls.clues.*;
import net.runelite.client.plugins.cluescrolls.clues.item.ItemRequirement;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.cluesolver.cluetask.*;
import net.runelite.client.plugins.microbot.cluesolver.util.ReflectionHelper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.function.Supplier;

@Slf4j
public class ClueSolverScript extends Script {
    static final String STATUS_WAITING = "Waiting for new clue...";
    static final String STATUS_STOPPED = "Stopped - press Start to resume";
    static final String STATUS_UNSUPPORTED_PREFIX = "Can't solve this clue (";
    private Future<?> currentTask;
    private Future<?> itemRequirementsTask;
    private volatile ClueTask activeTask;
    private ClueScroll currentClue;
    private volatile ClueScroll failedClue;
    private final ScheduledExecutorService executorService = newExecutorService();

    @Inject
    Client client;
    @Inject
    EventBus eventBus;
    @Inject
    ClueScrollPlugin clueScrollPlugin;
    @Inject
    ClueSolverOverlay overlay;
    @Inject
    ClueSolverPlugin clueSolverPlugin;

    // Factory map to link ClueScroll subclasses to ClueTask suppliers
    private final Map<Class<? extends ClueScroll>, Supplier<ClueTask>> taskFactoryMap = new HashMap<>();

    public ClueSolverScript() {
        initializeTaskFactoryMap();
    }

    private static ScheduledExecutorService newExecutorService() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(3);
        executor.setKeepAliveTime(60, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    private void initializeTaskFactoryMap() {
        taskFactoryMap.put(CoordinateClue.class, () -> new CoordinateClueTask(client, (CoordinateClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService));
        taskFactoryMap.put(EmoteClue.class, () -> new EmoteClueTask(client, (EmoteClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService));
        taskFactoryMap.put(CrypticClue.class, () -> new CrypticClueTask(client, (CrypticClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService));
        taskFactoryMap.put(MapClue.class, () -> new MapClueTask(client, (MapClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService));
        taskFactoryMap.put(FairyRingClue.class, () -> new FairyRingClueTask(client, (FairyRingClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService));
        taskFactoryMap.put(FaloTheBardClue.class, () -> new FaloTheBardClueTask(client, (FaloTheBardClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService));
        taskFactoryMap.put(MusicClue.class, () -> new MusicClueTask(client, (MusicClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService));
        taskFactoryMap.put(SkillChallengeClue.class, () -> new SkillChallengeClueTask(client, (SkillChallengeClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService));
        taskFactoryMap.put(AnagramClue.class, () -> new AnagramClueTask(client, (AnagramClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService));
        taskFactoryMap.put(ThreeStepCrypticClue.class, () -> new ThreeStepCrypticClueTask(client, (ThreeStepCrypticClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService));
        taskFactoryMap.put(HotColdClue.class, () -> new HotColdClueTask(client, (HotColdClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService, overlay::updateTaskStatus));
        taskFactoryMap.put(CipherClue.class, () -> new CipherClueTask(client, (CipherClue) currentClue, clueScrollPlugin, clueSolverPlugin, eventBus, executorService));
    }

    void resetForStart() {
        currentClue = null;
        overlay.updateTaskStatus(STATUS_WAITING);
    }

    public boolean start() {
        resetForStart();
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                processClues();
            } catch (Exception e) {
                log.error("Error in main scheduled task", e);
            }
        }, 0, 1, TimeUnit.SECONDS);

        return true;
    }



    void processClues() {
        if (executorService.isShutdown()) {
            log.warn("Executor service is shut down; skipping task submission.");
            return;
        }

        ClueScroll clue = clueScrollPlugin.getClue();
        ClueScroll failed = failedClue;
        if (failed != null) {
            if (failed.equals(clue)) {
                return;
            }
            failedClue = null;
        }
        if (clue != null && !clue.equals(currentClue)) {
            currentClue = clue;
            overlay.updateTaskStatus("New Clue Detected: " + clue.getClass().getSimpleName());
            log.info("New Clue Detected: {}", clue.getClass().getSimpleName());

            List<ItemRequirement> requiredItems = determineRequiredItems(clue);
            if (!requiredItems.isEmpty()) {
                if (itemRequirementsTask != null && !itemRequirementsTask.isDone()) {
                    log.warn("Previous item requirements task is still running, skipping this clue.");
                    return;
                }
                RequirementHandlerTask requirementHandlerTask = new RequirementHandlerTask(client, requiredItems, eventBus, clueScrollPlugin, clueSolverPlugin, executorService);

                CompletableFuture<Boolean> requirementFuture = new CompletableFuture<>();
                requirementHandlerTask.setFuture(requirementFuture);

                requirementFuture.thenRun(this::onRequirementsMet)
                        .exceptionally(ex -> {
                            log.error("Failed to fulfill requirements", ex);
                            overlay.updateTaskStatus("Requirement fulfillment failed");
                            return null;
                        });

                if (!executorService.isShutdown()) {
                   itemRequirementsTask = executorService.submit(requirementHandlerTask);
                }
            } else {
                startClueTask(createClueTaskForClue(clue));
            }
        } else {
            log.debug("No new clue detected or clue already being processed.");
        }
    }


    private List<ItemRequirement> determineRequiredItems(ClueScroll clue) {
        List<ItemRequirement> requiredItems = new ArrayList<>();

        try {
            Field itemRequirementsField = ReflectionHelper.getFieldFromClassHierarchy(clue.getClass(), "itemRequirements");
            if (itemRequirementsField != null) {
                itemRequirementsField.setAccessible(true);
                ItemRequirement[] clueItemRequirements = (ItemRequirement[]) itemRequirementsField.get(clue);

                if (clueItemRequirements != null) {
                    log.info("Added item requirements via reflection. Number of items: {}", clueItemRequirements.length);
                    for (ItemRequirement req : clueItemRequirements) {
                        if (req != null) {
                            requiredItems.add(req);
                            log.info("Item requirement detected: {}", req);
                        }
                    }
                } else {
                    log.warn("The itemRequirements field is null.");
                }
            } else {
                log.info("The clue does not have an 'itemRequirements' field.");
            }
        } catch (Exception e) {
            log.error("Error determining required items via reflection", e);
        }

        return requiredItems;
    }

    private ClueTask createClueTaskForClue(ClueScroll clue) {
        for (Class<?> type = clue.getClass(); type != null; type = type.getSuperclass()) {
            Supplier<ClueTask> taskSupplier = taskFactoryMap.get(type);
            if (taskSupplier != null) {
                return taskSupplier.get();
            }
        }
        return null;
    }

    private void onRequirementsMet() {
        if (currentClue != null) {
            overlay.updateTaskStatus("Starting clue task...");
            startClueTask(createClueTaskForClue(currentClue));
        }
    }

    private void startClueTask(ClueTask task) {
        if (task == null) {
            ClueScroll clue = currentClue;
            String clueType = clue != null ? clue.getClass().getSimpleName() : "unknown";
            log.warn("No task found for clue type: {}", clueType);
            overlay.updateTaskStatus(STATUS_UNSUPPORTED_PREFIX + clueType + ") - solve it yourself, the solver continues with your next clue");
            return;
        }

        activeTask = task;
        currentTask = executorService.submit(() -> {
            CompletableFuture<Boolean> future = new CompletableFuture<>();
            task.setFuture(future);
            task.run();

            try {
                boolean result = future.get();
                overlay.updateTaskStatus("Clue Task completed: " + (result ? "Success" : "Failed"));
                return result;
            } catch (Exception e) {
                log.error("Error executing clue task", e);
                return false;
            } finally {
                if (task instanceof HotColdClueTask && ((HotColdClueTask) task).hasFailedWithError()) {
                    parkCurrentClue(HotColdClueTask.STATUS_STOPPED_AFTER_ERROR);
                } else if (task instanceof CrypticClueTask && ((CrypticClueTask) task).hasUnknownLocation()) {
                    parkCurrentClue(CrypticClueTask.STATUS_LOCATION_UNKNOWN);
                } else {
                    resetCurrentClue();
                }
            }
        });
    }

    private void parkCurrentClue(String status) {
        failedClue = currentClue;
        currentClue = null;
        overlay.updateTaskStatus(status);
    }

    private void resetCurrentClue() {
        overlay.updateTaskStatus(STATUS_WAITING);
        currentClue = null;
    }

    @Override
    public void shutdown() {
        super.shutdown();
        if (currentTask != null && !currentTask.isDone()) {
            currentTask.cancel(true);
        }
        if (itemRequirementsTask != null && !itemRequirementsTask.isDone()) {
            itemRequirementsTask.cancel(true);
        }
        ClueTask task = activeTask;
        activeTask = null;
        if (task instanceof HotColdClueTask) {
            ((HotColdClueTask) task).stop();
        }
        failedClue = null;
        eventBus.unregister(this);

        overlay.updateTaskStatus(STATUS_STOPPED);
        log.info("Clue Solver Script stopped.");
    }

}
