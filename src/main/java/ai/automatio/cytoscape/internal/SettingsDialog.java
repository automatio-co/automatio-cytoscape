// Copyright (c) 2027 Automatio OÜ
// SPDX-License-Identifier: MIT

package ai.automatio.cytoscape.internal;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import org.cytoscape.util.swing.LookAndFeelUtil;
import org.cytoscape.util.swing.OpenBrowser;

class SettingsDialog extends JDialog {

    private static final String KEYS_URL = "https://automatio.ai/integrations?tab=api-keys";

    SettingsDialog(Window owner, String apiKey, OpenBrowser browser, Consumer<String> onSave) {
        super(owner, "Automatio Settings", ModalityType.APPLICATION_MODAL);
        JPasswordField key = new JPasswordField(apiKey, 32);
        key.setName("automatio.apiKey");
        JLabel problem = new JLabel(" ");
        problem.setForeground(LookAndFeelUtil.getErrorColor());

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 4, 12));
        JLabel label = new JLabel("API key of automatio.ai:");
        label.setLabelFor(key);
        JLabel note =
                new JLabel(
                        "<html><div width=\"380\">The key needs the permission \"Agent runs\"."
                                + " \"Max credits per job\" limits what one question can spend. The key"
                                + " is kept as plain text in the CytoscapeConfiguration folder; empty"
                                + " the field to remove it.</div></html>");
        LookAndFeelUtil.makeSmall(note);
        for (JComponent part : new JComponent[] {label, key, problem, note}) {
            part.setAlignmentX(LEFT_ALIGNMENT);
            content.add(part);
            content.add(Box.createVerticalStrut(4));
        }

        JButton make = new JButton("Make an API key");
        make.setToolTipText(KEYS_URL);
        make.addActionListener(e -> browser.openURL(KEYS_URL));
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        JButton save = new JButton("Save");
        save.addActionListener(
                e -> {
                    String text = new String(key.getPassword()).strip();
                    if (text.matches("[\\x21-\\x7e]*")) {
                        onSave.accept(text);
                        dispose();
                    } else {
                        problem.setText("This is not an API key.");
                    }
                });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(make);
        buttons.add(cancel);
        buttons.add(save);

        add(content, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        LookAndFeelUtil.setDefaultOkCancelKeyStrokes(
                getRootPane(), save.getAction(), cancel.getAction());
        getRootPane().setDefaultButton(save);
        pack();
        setLocationRelativeTo(owner);
    }
}
