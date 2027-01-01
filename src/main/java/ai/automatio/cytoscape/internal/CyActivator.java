// Copyright (c) 2027 Automatio OÜ
// SPDX-License-Identifier: MIT

package ai.automatio.cytoscape.internal;

import static org.cytoscape.work.ServiceProperties.COMMAND;
import static org.cytoscape.work.ServiceProperties.COMMAND_DESCRIPTION;
import static org.cytoscape.work.ServiceProperties.COMMAND_EXAMPLE_JSON;
import static org.cytoscape.work.ServiceProperties.COMMAND_LONG_DESCRIPTION;
import static org.cytoscape.work.ServiceProperties.COMMAND_NAMESPACE;
import static org.cytoscape.work.ServiceProperties.COMMAND_SUPPORTS_JSON;
import static org.cytoscape.work.ServiceProperties.PREFERRED_MENU;

import ai.automatio.cytoscape.internal.AskDialog.Selection;
import ai.automatio.cytoscape.internal.AskDialog.Selection.Kind;
import java.awt.EventQueue;
import java.awt.event.ActionEvent;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import javax.swing.JFrame;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import org.cytoscape.application.CyApplicationConfiguration;
import org.cytoscape.application.CyApplicationManager;
import org.cytoscape.application.swing.AbstractCyAction;
import org.cytoscape.application.swing.CyAction;
import org.cytoscape.application.swing.CyEdgeViewContextMenuFactory;
import org.cytoscape.application.swing.CyMenuItem;
import org.cytoscape.application.swing.CyNodeViewContextMenuFactory;
import org.cytoscape.application.swing.CySwingApplication;
import org.cytoscape.application.swing.CytoPanel;
import org.cytoscape.application.swing.CytoPanelComponent;
import org.cytoscape.application.swing.CytoPanelName;
import org.cytoscape.application.swing.CytoPanelState;
import org.cytoscape.io.util.StreamUtil;
import org.cytoscape.model.CyIdentifiable;
import org.cytoscape.model.CyNetwork;
import org.cytoscape.model.CyTableUtil;
import org.cytoscape.service.util.AbstractCyActivator;
import org.cytoscape.util.swing.OpenBrowser;
import org.cytoscape.work.AbstractTaskFactory;
import org.cytoscape.work.TaskFactory;
import org.cytoscape.work.TaskIterator;
import org.osgi.framework.BundleContext;

/** Connects the parts of the app with Cytoscape. */
public class CyActivator extends AbstractCyActivator {

    private CySwingApplication desktop;
    private CyApplicationManager application;
    private OpenBrowser browser;
    private TaskStore store;
    private TaskRunner runner;
    private AnswersPanel panel;

    @Override
    public void start(BundleContext context) {
        desktop = getService(context, CySwingApplication.class);
        application = getService(context, CyApplicationManager.class);
        browser = getService(context, OpenBrowser.class);
        // The folder Cytoscape offers has the version in its name, an update would start empty.
        Path folder =
                getService(context, CyApplicationConfiguration.class)
                        .getConfigurationDirectoryLocation()
                        .toPath();
        store = new TaskStore(folder.resolve("app-data/ai.automatio.cytoscape/questions.json"));
        EventQueue.invokeLater(
                () -> {
                    panel =
                            new AnswersPanel(
                                    browser,
                                    () -> ask(currentSelection()),
                                    this::showSettings,
                                    this::write,
                                    task -> runner.remove(task.id()));
                    panel.setTasks(store.getAll());
                    registerService(context, panel, CytoPanelComponent.class);
                });
        runner =
                new TaskRunner(
                        store,
                        new AutomatioClient(getService(context, StreamUtil.class)),
                        () -> EventQueue.invokeLater(() -> panel.setTasks(store.getAll())));

        registerService(context, new MenuAction(), CyAction.class);
        Properties inAppsMenu = properties(Map.of(PREFERRED_MENU, "Apps"));
        CyNodeViewContextMenuFactory nodeMenu =
                (view, node) ->
                        item(
                                "Ask Automatio About the Selected Nodes...",
                                view.getModel(),
                                node.getModel(),
                                Kind.NODES);
        CyEdgeViewContextMenuFactory edgeMenu =
                (view, edge) ->
                        item(
                                "Ask Automatio About the Selected Edges...",
                                view.getModel(),
                                edge.getModel(),
                                Kind.EDGES);
        registerService(context, nodeMenu, CyNodeViewContextMenuFactory.class, inAppsMenu);
        registerService(context, edgeMenu, CyEdgeViewContextMenuFactory.class, inAppsMenu);

        TaskFactory command =
                new AbstractTaskFactory() {
                    @Override
                    public TaskIterator createTaskIterator() {
                        return new TaskIterator(new AskTask(store, runner));
                    }
                };
        registerService(
                context,
                command,
                TaskFactory.class,
                properties(
                        Map.of(
                                COMMAND_NAMESPACE,
                                "automatio",
                                COMMAND,
                                "ask",
                                COMMAND_DESCRIPTION,
                                "Ask a web research agent a question",
                                COMMAND_LONG_DESCRIPTION,
                                "Sends a question to the agent of automatio.ai, waits for the answer"
                                        + " and returns it as Markdown text with links to the sources."
                                        + " Needs an API key in the settings of the Automatio panel and"
                                        + " spends credits of that account.",
                                COMMAND_SUPPORTS_JSON,
                                "true",
                                COMMAND_EXAMPLE_JSON,
                                "{\"answer\": \"All three ...\", \"creditsSpent\": 40}")));
    }

    @Override
    public void shutDown() {
        if (runner != null) {
            runner.stop();
        }
        super.shutDown();
    }

    private static Properties properties(Map<String, String> values) {
        Properties properties = new Properties();
        properties.putAll(values);
        return properties;
    }

    private class MenuAction extends AbstractCyAction {

        MenuAction() {
            super("Ask Automatio...");
            setPreferredMenu("Apps");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            ask(currentSelection());
        }
    }

    private CyMenuItem item(String text, CyNetwork network, CyIdentifiable clicked, Kind kind) {
        JMenuItem item = new JMenuItem(text);
        item.addActionListener(
                e -> {
                    Set<CyIdentifiable> elements = new LinkedHashSet<>(List.of(clicked));
                    elements.addAll(selected(network, kind));
                    ask(new Selection(network, elements, kind));
                });
        return new CyMenuItem(item, 1000);
    }

    /** The selected nodes, or the selected edges when no node is selected. */
    private Selection currentSelection() {
        CyNetwork network = application.getCurrentNetwork();
        if (network == null) {
            return new Selection(null, List.of(), Kind.NODES);
        }
        Collection<? extends CyIdentifiable> nodes = selected(network, Kind.NODES);
        return nodes.isEmpty()
                ? new Selection(network, selected(network, Kind.EDGES), Kind.EDGES)
                : new Selection(network, nodes, Kind.NODES);
    }

    private static Collection<? extends CyIdentifiable> selected(CyNetwork network, Kind kind) {
        return kind == Kind.NODES
                ? CyTableUtil.getNodesInState(network, CyNetwork.SELECTED, true)
                : CyTableUtil.getEdgesInState(network, CyNetwork.SELECTED, true);
    }

    private void ask(Selection selection) {
        showPanel();
        if (store.getApiKey().isEmpty()) {
            showSettings();
        }
        if (store.getApiKey().isEmpty()) {
            return;
        }
        new AskDialog(
                        frame(),
                        selection,
                        (question, fill, goal) -> {
                            ResearchTask task = runner.ask(question, fill, goal);
                            panel.setTasks(store.getAll());
                            panel.select(task.id());
                        })
                .setVisible(true);
    }

    private void showSettings() {
        new SettingsDialog(
                        frame(),
                        store.getApiKey(),
                        browser,
                        key -> {
                            store.setApiKey(key);
                            runner.retryNow();
                        })
                .setVisible(true);
    }

    private void showPanel() {
        CytoPanel side = desktop.getCytoPanel(CytoPanelName.EAST);
        if (side.getState() == CytoPanelState.HIDE) {
            side.setState(CytoPanelState.DOCK);
        }
        int index = side.indexOfComponent(panel.getIdentifier());
        if (index >= 0) {
            side.setSelectedIndex(index);
        }
        EventQueue.invokeLater(panel::makeReadable);
    }

    private void write(ResearchTask task) {
        CyNetwork network = application.getCurrentNetwork();
        try {
            if (network == null) {
                throw new IllegalArgumentException("Open the network first.");
            }
            Map<String, AnswerTable.Row> rows = AnswerTable.read(task.answer());
            if (rows.isEmpty()) {
                throw new IllegalArgumentException("The answer has no table with values.");
            }
            int count = NodeColumns.write(network, task.fill(), rows);
            String column = task.fill().valueColumn();
            say(
                    "%d nodes have a value in the columns \"%s\" and \"%s source\"."
                            .formatted(count, column, column),
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (IllegalArgumentException e) {
            say(e.getMessage(), JOptionPane.WARNING_MESSAGE);
        }
    }

    private void say(String text, int kind) {
        JOptionPane.showMessageDialog(frame(), text, "Automatio", kind);
    }

    private JFrame frame() {
        return desktop.getJFrame();
    }
}
