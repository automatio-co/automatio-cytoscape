// Copyright (c) 2027 Automatio OÜ
// SPDX-License-Identifier: MIT

package ai.automatio.cytoscape.internal;

import ai.automatio.cytoscape.internal.ResearchTask.Fill;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.Collection;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import org.cytoscape.model.CyIdentifiable;
import org.cytoscape.model.CyNetwork;
import org.cytoscape.util.swing.LookAndFeelUtil;

class AskDialog extends JDialog {

    /** The selected nodes or edges; both may be missing. */
    record Selection(CyNetwork network, Collection<? extends CyIdentifiable> elements, Kind kind) {

        enum Kind {
            NODES,
            EDGES
        }

        boolean isEmpty() {
            return elements.isEmpty();
        }

        String kindText() {
            return kind == Kind.NODES ? "nodes" : "edges";
        }
    }

    interface Listener {
        void ask(String question, Fill fill, String goal);
    }

    private static final int TABLE_LIMIT = 50;

    private static final String CHOOSE = "Choose one, or write your own question";
    private static final List<String> NODE_EXAMPLES =
            List.of(
                    CHOOSE,
                    "What do these have in common? Link a source for each point.",
                    "Which of these is the newest to be linked with a disease? Link the article.",
                    "What is the main function of each one?",
                    "In which year was each one first described?");
    private static final List<String> EDGE_EXAMPLES =
            List.of(
                    CHOOSE,
                    "What is published about these links? Name the strongest evidence for each one.",
                    "Are there reports that contradict one of these links? Link them.");
    private static final List<String> FREE_EXAMPLES =
            List.of(
                    CHOOSE,
                    "Which public datasets of protein interactions in yeast were updated this year?"
                            + " Link each one.");

    private final transient Selection selection;
    private final transient Listener listener;
    private final JPanel fields = new JPanel(new GridBagLayout());
    private final JTextArea question = area(5);
    private final JTextArea names = area(7);
    private final JComboBox<String> column = new JComboBox<>();
    private final JCheckBox isTable =
            new JCheckBox("Ask for one value per node, to fill a column:");
    private final JTextField valueColumn = new JTextField(20);
    private final JLabel problem = new JLabel(" ");

    AskDialog(Window owner, Selection selection, Listener listener) {
        super(owner, "Ask Automatio", ModalityType.APPLICATION_MODAL);
        this.selection = selection;
        this.listener = listener;
        boolean hasNodes = !selection.isEmpty() && selection.kind() == Selection.Kind.NODES;

        JComboBox<String> examples = new JComboBox<>();
        List<String> texts = FREE_EXAMPLES;
        if (!selection.isEmpty()) {
            texts = hasNodes ? NODE_EXAMPLES : EDGE_EXAMPLES;
        }
        texts.forEach(examples::addItem);
        examples.setPrototypeDisplayValue("x".repeat(60));
        examples.addActionListener(
                e -> {
                    if (examples.getSelectedIndex() > 0) {
                        question.setText((String) examples.getSelectedItem());
                    }
                });

        name(examples, "examples");
        name(question, "question");
        name(names, "names");
        name(column, "column");
        name(isTable, "isTable");
        name(valueColumn, "valueColumn");

        row("Examples:", examples, 0);
        row("Question:", new JScrollPane(question), 1);
        if (!selection.isEmpty()) {
            CyNetwork network = selection.network();
            NodeColumns.textColumns(
                            hasNodes
                                    ? network.getDefaultNodeTable()
                                    : network.getDefaultEdgeTable())
                    .forEach(column::addItem);
            column.addActionListener(e -> showNames());
            showNames();
            row("Names from column:", column, 0);
            row("Names (" + selection.kindText() + "):", new JScrollPane(names), 1);
        }
        if (hasNodes) {
            valueColumn.setEnabled(false);
            isTable.addActionListener(e -> valueColumn.setEnabled(isTable.isSelected()));
            JPanel fill = new JPanel(new BorderLayout(6, 0));
            fill.add(isTable, BorderLayout.WEST);
            fill.add(valueColumn, BorderLayout.CENTER);
            row("", fill, 0);
        }
        JLabel note =
                new JLabel(
                        selection.isEmpty()
                                ? "The question is sent to automatio.ai, where an LLM answers."
                                : "The question, the names and a short instruction are sent to"
                                        + " automatio.ai. Nothing else of the network is sent.");
        LookAndFeelUtil.makeSmall(note);
        problem.setForeground(LookAndFeelUtil.getErrorColor());
        row("", note, 0);
        row("", problem, 0);

        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JButton ask = new JButton("Ask");
        ask.addActionListener(e -> ask());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancel);
        buttons.add(ask);

        fields.setBorder(BorderFactory.createEmptyBorder(12, 12, 0, 12));
        add(fields, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        pack();
        setLocationRelativeTo(owner);
    }

    private void showNames() {
        names.setText(
                String.join(
                        "\n",
                        NodeColumns.names(
                                selection.network(),
                                selection.elements(),
                                (String) column.getSelectedItem())));
        names.setCaretPosition(0);
    }

    private void ask() {
        String text = names.getText().strip();
        String goal =
                Goal.build(question.getText(), selection.kindText(), text, isTable.isSelected());
        String wrong = problem(text, goal);
        if (wrong != null) {
            problem.setText(wrong);
            return;
        }
        Fill fill =
                isTable.isSelected()
                        ? new Fill((String) column.getSelectedItem(), valueColumn.getText().strip())
                        : null;
        dispose();
        listener.ask(question.getText().strip(), fill, goal);
    }

    private String problem(String text, String goal) {
        if (question.getText().isBlank()) {
            return "Write a question.";
        }
        if (!selection.isEmpty() && text.isEmpty()) {
            return "This column has no names. Choose another one.";
        }
        if (isTable.isSelected() && valueColumn.getText().isBlank()) {
            return "Write the name of the column to fill.";
        }
        if (isTable.isSelected() && text.lines().count() > TABLE_LIMIT) {
            return "One question can fill at most " + TABLE_LIMIT + " nodes. Select fewer.";
        }
        if (goal.length() > Goal.MAX_LENGTH) {
            return "Question and names are too long (%,d of %,d characters). Select fewer."
                    .formatted(goal.length(), Goal.MAX_LENGTH);
        }
        return null;
    }

    private void row(String label, JComponent field, double weight) {
        GridBagConstraints place = new GridBagConstraints();
        place.gridy = fields.getComponentCount();
        place.insets = new Insets(4, 4, 4, 4);
        place.anchor = GridBagConstraints.NORTHWEST;
        fields.add(new JLabel(label), place);
        place.gridx = 1;
        place.weightx = 1;
        place.weighty = weight;
        place.fill = GridBagConstraints.BOTH;
        fields.add(field, place);
    }

    private static JTextArea area(int rows) {
        JTextArea area = new JTextArea(rows, 50);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        return area;
    }

    private static void name(JComponent component, String name) {
        component.setName("automatio." + name);
    }
}
