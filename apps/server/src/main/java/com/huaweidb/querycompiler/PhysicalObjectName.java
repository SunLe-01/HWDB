package com.huaweidb.querycompiler;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

public record PhysicalObjectName(String catalog, String schema, String table) {

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_$]{0,127}");

    public PhysicalObjectName {
        requireIdentifier(catalog);
        requireIdentifier(schema);
        requireIdentifier(table);
        if (!"mysql".equalsIgnoreCase(catalog)) {
            throw new IllegalArgumentException("Only allowlisted MySQL objects are supported");
        }
    }

    public static PhysicalObjectName parse(String value) {
        Objects.requireNonNull(value, "value");
        String[] parts = value.split("\\.", -1);
        if (parts.length != 3) {
            throw new IllegalArgumentException("Physical object must use catalog.schema.table");
        }
        return new PhysicalObjectName(parts[0], parts[1], parts[2]);
    }

    public List<String> sqlIdentifierParts() {
        return List.of(schema, table);
    }

    public String qualifiedTable() {
        return schema + "." + table;
    }

    public String qualifiedColumn(String column) {
        requireIdentifier(column);
        return qualifiedTable() + "." + column;
    }

    private static void requireIdentifier(String value) {
        if (value == null || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("Physical identifier is not allowlisted");
        }
    }
}
