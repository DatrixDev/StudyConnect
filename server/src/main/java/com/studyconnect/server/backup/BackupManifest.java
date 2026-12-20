package com.studyconnect.server.backup;

import java.util.List;





public record BackupManifest(int format, String createdAt, String kind, String requestedBy, Database database,
                             List<Entry> entries, List<Storage> storage, List<Component> components,
                             List<MissingFile> missingFiles) {

    public static final int FORMAT = 1;
    public static final String NAME = "manifest.json";
    public static final String DATABASE_ENTRY = "database/studyconnect.sql";

    public record Database(String name, Integer schemaVersion, List<Table> tables, int triggers, int views,
                           String entry) {
        public long totalRows() {
            return tables == null ? 0 : tables.stream().mapToLong(Table::rows).sum();
        }
    }

    public record Table(String name, long rows) {
    }


    public record Entry(String path, long bytes, String sha256) {
    }






    public record Storage(String component, String directory, int files, long bytes, List<String> skipped) {
    }


    public record Component(String name, String status, String detail) {
        public boolean failed() {
            return "FAILED".equals(status);
        }
    }


    public record MissingFile(String component, String name) {
    }

    public Entry entry(String path) {
        if (entries == null) return null;
        for (Entry entry : entries) {
            if (entry.path().equals(path)) return entry;
        }
        return null;
    }
}
