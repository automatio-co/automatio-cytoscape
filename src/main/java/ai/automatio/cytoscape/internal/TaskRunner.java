// Copyright (c) 2027 Automatio OÜ
// SPDX-License-Identifier: MIT

package ai.automatio.cytoscape.internal;

import ai.automatio.cytoscape.internal.AutomatioClient.Reply;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Takes the questions to automatio.ai and looks for their answers, one call at a time. */
class TaskRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaskRunner.class);
    private static final int SECONDS_BETWEEN_LOOKS = 5;
    private static final long PAUSE_AFTER_TROUBLE = TimeUnit.SECONDS.toNanos(30);

    private final TaskStore store;
    private final AutomatioClient client;
    private final Runnable onChange;
    private final ScheduledExecutorService executor;
    private long nextLook = System.nanoTime();

    TaskRunner(TaskStore store, AutomatioClient client, Runnable onChange) {
        this.store = store;
        this.client = client;
        this.onChange = onChange;
        executor =
                Executors.newSingleThreadScheduledExecutor(
                        runnable -> {
                            Thread thread = new Thread(runnable, "Automatio");
                            thread.setDaemon(true);
                            return thread;
                        });
        executor.scheduleWithFixedDelay(this::look, 0, SECONDS_BETWEEN_LOOKS, TimeUnit.SECONDS);
    }

    ResearchTask ask(String question, ResearchTask.Fill fill, String goal) {
        ResearchTask task = ResearchTask.create(UUID.randomUUID().toString(), question, fill, goal);
        store.add(task);
        onChange.run();
        retryNow();
        return task;
    }

    /** Ends a pause, for example because there is a new API key. */
    void retryNow() {
        executor.execute(
                () -> {
                    nextLook = System.nanoTime();
                    look();
                });
    }

    void remove(String id) {
        store.remove(id);
        onChange.run();
    }

    void stop() {
        executor.shutdownNow();
    }

    private void look() {
        if (System.nanoTime() - nextLook < 0) {
            return;
        }
        try {
            List<ResearchTask> running =
                    store.getAll().stream().filter(ResearchTask::isRunning).toList();
            for (ResearchTask task : running) {
                Reply reply = call(task);
                store.update(task.after(reply));
                onChange.run();
                if (reply instanceof Reply.Later) {
                    nextLook = System.nanoTime() + PAUSE_AFTER_TROUBLE;
                    return;
                }
            }
        } catch (RuntimeException e) {
            // Thrown on, it would end the schedule.
            LOGGER.error("Failed to look for answers", e);
        }
    }

    private Reply call(ResearchTask task) {
        String key = store.getApiKey();
        if (key.isEmpty()) {
            return new Reply.Later("Enter an API key of automatio.ai in the settings first.");
        }
        return task.jobId() == null
                ? client.start(key, task.id(), task.goal())
                : client.read(key, task.jobId());
    }
}
