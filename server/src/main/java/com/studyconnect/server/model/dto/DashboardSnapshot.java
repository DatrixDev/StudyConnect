package com.studyconnect.server.model.dto;

import java.util.List;

public record DashboardSnapshot(
        String serverIp,
        int serverPort,
        boolean serverRunning,
        int onlineClients,
        int onlineUsers,
        long totalUsers,
        long totalPosts,
        long postsToday,
        long uptimeMillis,
        int threadCount,
        int cpuPercent,
        long usedMemoryBytes,
        long totalMemoryBytes,
        List<ConnectedClientDTO> clients,
        List<ServiceStatusDTO> services
) {
}
