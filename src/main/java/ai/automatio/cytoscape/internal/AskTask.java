// Copyright (c) 2027 Automatio OÜ
// SPDX-License-Identifier: MIT

package ai.automatio.cytoscape.internal;

import com.google.gson.Gson;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.cytoscape.work.AbstractTask;
import org.cytoscape.work.ObservableTask;
import org.cytoscape.work.ProvidesTitle;
import org.cytoscape.work.TaskMonitor;
import org.cytoscape.work.Tunable;
import org.cytoscape.work.json.JSONResult;

/** The command "automatio ask", for scripts: it waits for the answer. */
public class AskTask extends AbstractTask implements ObservableTask {

    @Tunable(
            description = "Question",
            longDescription = "What the agent should find out, in your own words.",
            exampleStringValue = "What do these have in common? Link a source for each point.",
            required = true)
    public String question = "";

    @Tunable(
            description = "Names",
            longDescription =
                    "The names the question is about, for example of genes, separated by commas.",
            exampleStringValue = "BRCA1,RAD51,PALB2")
    public String names = "";

    private final TaskStore store;
    private final TaskRunner runner;
    private ResearchTask result;

    AskTask(TaskStore store, TaskRunner runner) {
        this.store = store;
        this.runner = runner;
    }

    @ProvidesTitle
    public String getTitle() {
        return "Ask Automatio";
    }

    @Override
    public void run(TaskMonitor monitor) throws InterruptedException {
        monitor.setTitle("Ask Automatio");
        if (question.isBlank()) {
            throw new IllegalArgumentException("The question is missing.");
        }
        if (store.getApiKey().isEmpty()) {
            throw new IllegalStateException(
                    "Enter an API key of automatio.ai in the settings first.");
        }
        String goal = Goal.build(question, "names", names.replaceAll("\\s*,\\s*", "\n"), false);
        if (goal.length() > Goal.MAX_LENGTH) {
            throw new IllegalArgumentException("Question and names are too long.");
        }
        monitor.setStatusMessage("The agent is working.");
        String id = runner.ask(question.strip(), null, goal).id();
        while (!cancelled) {
            Optional<ResearchTask> task = store.get(id);
            if (task.isEmpty()) {
                throw new IllegalStateException("The question was removed.");
            }
            if (!task.get().isRunning()) {
                result = task.get();
                if (result.state() == ResearchTask.State.FAILED) {
                    throw new IllegalStateException(result.note());
                }
                return;
            }
            Thread.sleep(500);
        }
    }

    @Override
    public <R> R getResults(Class<? extends R> type) {
        if (type == String.class) {
            return type.cast(result == null ? "" : result.answer());
        }
        if (type == JSONResult.class) {
            JSONResult json =
                    () ->
                            result == null
                                    ? "{}"
                                    : new Gson()
                                            .toJson(
                                                    Map.of(
                                                            "answer",
                                                            result.answer(),
                                                            "creditsSpent",
                                                            result.credits()));
            return type.cast(json);
        }
        return null;
    }

    @Override
    public List<Class<?>> getResultClasses() {
        return List.of(String.class, JSONResult.class);
    }
}
