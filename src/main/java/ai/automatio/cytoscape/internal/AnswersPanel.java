// Copyright (c) 2027 Automatio OÜ
// SPDX-License-Identifier: MIT

package ai.automatio.cytoscape.internal;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.HyperlinkEvent;
import org.cytoscape.application.swing.CytoPanelComponent2;
import org.cytoscape.application.swing.CytoPanelName;
import org.cytoscape.util.swing.LookAndFeelUtil;
import org.cytoscape.util.swing.OpenBrowser;

/** The tab in the results panel: the questions, and the chosen answer under them. */
class AnswersPanel extends JPanel implements CytoPanelComponent2 {

    private static final int WIDTH = 440;
    private static final int MIN_WIDTH = 300;

    private final transient OpenBrowser browser;
    private final DefaultListModel<ResearchTask> model = new DefaultListModel<>();
    private final JList<ResearchTask> list =
            new JList<>(model) {
                @Override
                public boolean getScrollableTracksViewportWidth() {
                    return true;
                }
            };
    private final JEditorPane answer = new JEditorPane();
    private final JButton copy;
    private final JButton write;
    private final JButton remove;
    private transient ResearchTask shown;
    private boolean isUpdating;

    AnswersPanel(
            OpenBrowser browser,
            Runnable onNew,
            Runnable onSettings,
            Consumer<ResearchTask> onWrite,
            Consumer<ResearchTask> onRemove) {
        super(new BorderLayout());
        this.browser = browser;
        JButton ask = button("new", "Ask...", onNew);
        ask.setToolTipText("Ask about the selected nodes or edges, or without a selection");
        copy =
                button(
                        "copy",
                        "Copy",
                        () ->
                                Toolkit.getDefaultToolkit()
                                        .getSystemClipboard()
                                        .setContents(new StringSelection(shown.answer()), null));
        write = button("write", "Write to node table", () -> onWrite.accept(shown));
        remove = button("remove", "Remove", () -> onRemove.accept(shown));
        // Two short rows: this panel is often narrow.
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(row(copy, remove), BorderLayout.NORTH);
        bottom.add(row(write), BorderLayout.SOUTH);

        list.setName("automatio.questions");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new QuestionRenderer());
        list.addListSelectionListener(
                e -> {
                    if (!e.getValueIsAdjusting() && !isUpdating) {
                        show(list.getSelectedValue());
                    }
                });

        answer.setName("automatio.answer");
        answer.setEditable(false);
        answer.setContentType("text/html");
        answer.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        answer.setFont(UIManager.getFont("Label.font"));
        answer.addHyperlinkListener(this::followLink);

        JSplitPane split =
                new JSplitPane(
                        JSplitPane.VERTICAL_SPLIT, new JScrollPane(list), new JScrollPane(answer));
        split.setDividerLocation(120);
        add(row(ask, button("settings", "Settings...", onSettings)), BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(WIDTH, 500));
        show(null);
    }

    @Override
    public String getIdentifier() {
        return "ai.automatio.answers";
    }

    @Override
    public Component getComponent() {
        return this;
    }

    @Override
    public CytoPanelName getCytoPanelName() {
        return CytoPanelName.EAST;
    }

    @Override
    public String getTitle() {
        return "Automatio";
    }

    @Override
    public Icon getIcon() {
        return new ImageIcon(AnswersPanel.class.getResource("automatio.png"));
    }

    /** Cytoscape opens its results panel too narrow to read in. */
    void makeReadable() {
        if (SwingUtilities.getAncestorOfClass(JSplitPane.class, this) instanceof JSplitPane outer
                && outer.getOrientation() == JSplitPane.HORIZONTAL_SPLIT
                && SwingUtilities.isDescendingFrom(this, outer.getRightComponent())
                && getWidth() < MIN_WIDTH) {
            outer.setDividerLocation(outer.getWidth() - Math.min(WIDTH, outer.getWidth() / 2));
        }
    }

    /** Shows the tasks as they are now, and keeps the chosen one. */
    void setTasks(List<ResearchTask> tasks) {
        ResearchTask chosen = list.getSelectedValue();
        isUpdating = true;
        model.clear();
        tasks.forEach(model::addElement);
        isUpdating = false;
        if (chosen != null) {
            select(chosen.id());
        }
        show(list.getSelectedValue());
    }

    void select(String id) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).id().equals(id)) {
                list.setSelectedIndex(i);
                list.ensureIndexIsVisible(i);
            }
        }
    }

    private void show(ResearchTask task) {
        boolean isAnswered = task != null && task.state() == ResearchTask.State.DONE;
        copy.setEnabled(isAnswered);
        write.setEnabled(isAnswered && task.fill() != null);
        remove.setEnabled(task != null);
        if (task == null || !task.equals(shown)) {
            answer.setText("<html><body>" + body(task) + "</body></html>");
            answer.setCaretPosition(0);
            shown = task;
        }
    }

    private static String body(ResearchTask task) {
        if (task == null) {
            return paragraph(
                    "Select nodes or edges and press \"Ask...\", or right-click one and choose Apps,"
                            + " Ask Automatio. An answer stays here until you remove it.");
        }
        String question = "<p><b>" + escape(task.question()).replace("\n", "<br>") + "</b></p>";
        if (task.state() == ResearchTask.State.DONE) {
            return question
                    + (task.answer().isBlank()
                            ? paragraph("The agent left no text.")
                            : AnswerHtml.render(task.answer()))
                    + paragraph(
                            "Written by an LLM: check what matters. "
                                    + task.credits()
                                    + " credits.");
        }
        return question
                + paragraph(
                        task.note() == null
                                ? "The agent is working. An answer usually takes a few minutes."
                                : task.note());
    }

    private static String paragraph(String text) {
        return "<p>" + escape(text) + "</p>";
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void followLink(HyperlinkEvent event) {
        String url = event.getDescription();
        if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
            if (url.matches("(?i)https?://.*")) {
                browser.openURL(url);
            }
        } else {
            answer.setToolTipText(
                    event.getEventType() == HyperlinkEvent.EventType.ENTERED ? url : null);
        }
    }

    private static JButton button(String name, String text, Runnable action) {
        JButton button = new JButton(text);
        button.setName("automatio." + name);
        button.addActionListener(e -> action.run());
        LookAndFeelUtil.makeSmall(button);
        return button;
    }

    private static JPanel row(JButton... buttons) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        for (JButton button : buttons) {
            row.add(button);
        }
        return row;
    }

    private static class QuestionRenderer extends DefaultListCellRenderer {

        @Override
        public Component getListCellRendererComponent(
                JList<?> questions,
                Object value,
                int index,
                boolean isSelected,
                boolean cellHasFocus) {
            ResearchTask task = (ResearchTask) value;
            String state =
                    switch (task.state()) {
                        case RUNNING -> "[working]  ";
                        case DONE -> "[done]  ";
                        case FAILED -> "[failed]  ";
                    };
            JLabel label =
                    (JLabel)
                            super.getListCellRendererComponent(
                                    questions, "", index, isSelected, cellHasFocus);
            label.setText(state + task.question().lines().findFirst().orElse(""));
            return label;
        }
    }
}
