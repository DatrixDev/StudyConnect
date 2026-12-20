package com.studyconnect.server.model.database;









public final class DatabaseTime {

    public static final String MOMENT = "(NOW(3) - INTERVAL ? MICROSECOND)";

    private DatabaseTime() {
    }


    public static long agoMicros(long serverMillis) {
        return (System.currentTimeMillis() - serverMillis) * 1_000L;
    }
}
