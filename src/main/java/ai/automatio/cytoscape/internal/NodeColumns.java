// Copyright (c) 2027 Automatio OÜ
// SPDX-License-Identifier: MIT

package ai.automatio.cytoscape.internal;

import ai.automatio.cytoscape.internal.AnswerTable.Row;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.cytoscape.model.CyColumn;
import org.cytoscape.model.CyIdentifiable;
import org.cytoscape.model.CyNetwork;
import org.cytoscape.model.CyRow;
import org.cytoscape.model.CyTable;

/** Reads names from a table of a network and writes values to its node table. */
final class NodeColumns {

    private NodeColumns() {}

    /** The names of the columns that hold text, the one Cytoscape shows as the name first. */
    static List<String> textColumns(CyTable table) {
        return table.getColumns().stream()
                .filter(column -> column.getType() == String.class)
                .map(CyColumn::getName)
                .sorted(
                        (a, b) ->
                                Boolean.compare(CyNetwork.NAME.equals(b), CyNetwork.NAME.equals(a)))
                .toList();
    }

    static List<String> names(
            CyNetwork network, Collection<? extends CyIdentifiable> elements, String column) {
        return elements.stream()
                .map(element -> network.getRow(element).get(column, String.class))
                .filter(name -> name != null && !name.isBlank())
                .map(name -> name.strip().replaceAll("\\s+", " "))
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    /**
     * Writes the values to the column, and their sources to a second one. Numbers become a column
     * of numbers, so that a style can use them.
     *
     * @return the number of nodes that got a value
     * @throws IllegalArgumentException with a text for the user, before anything is written
     */
    static int write(CyNetwork network, ResearchTask.Fill fill, Map<String, Row> rows) {
        CyTable table = network.getDefaultNodeTable();
        if (table.getColumn(fill.nameColumn()) == null) {
            throw new IllegalArgumentException(
                    "The current network has no node column \"" + fill.nameColumn() + "\".");
        }
        boolean isNumeric = rows.values().stream().allMatch(row -> isNumber(row.value()));
        Class<?> type = isNumeric ? Double.class : String.class;
        String sourceColumn = fill.valueColumn() + " source";
        check(table, fill.valueColumn(), type);
        check(table, sourceColumn, String.class);

        List<CyRow> targets =
                table.getAllRows().stream()
                        .filter(target -> find(target, fill.nameColumn(), rows) != null)
                        .toList();
        if (targets.isEmpty()) {
            throw new IllegalArgumentException(
                    "No node of the current network has one of the names in the answer.");
        }
        create(table, fill.valueColumn(), type);
        create(table, sourceColumn, String.class);
        for (CyRow target : targets) {
            Row row = find(target, fill.nameColumn(), rows);
            target.set(
                    fill.valueColumn(),
                    isNumeric ? (Object) Double.valueOf(row.value()) : row.value());
            target.set(sourceColumn, row.source());
        }
        return targets.size();
    }

    private static Row find(CyRow target, String nameColumn, Map<String, Row> rows) {
        String name = target.get(nameColumn, String.class);
        return name == null ? null : rows.get(name.strip().replaceAll("\\s+", " "));
    }

    private static boolean isNumber(String value) {
        return value.matches("[-+]?\\d+(\\.\\d+)?([eE][-+]?\\d+)?");
    }

    private static void check(CyTable table, String name, Class<?> type) {
        CyColumn column = table.getColumn(name);
        if (column != null
                && (column.getType() != type || column.isImmutable() || column.isPrimaryKey())) {
            throw new IllegalArgumentException(
                    "The node table already has a column \"" + name + "\" of another kind.");
        }
    }

    private static void create(CyTable table, String name, Class<?> type) {
        if (table.getColumn(name) == null) {
            table.createColumn(name, type, false);
        }
    }
}
