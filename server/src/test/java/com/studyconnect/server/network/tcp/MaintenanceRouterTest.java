package com.studyconnect.server.network.tcp;

import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.server.backup.MaintenanceMode;
import com.studyconnect.server.network.udp.AudioRelayServer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaintenanceRouterTest {

    private static Response<String> send(RequestRouter router, ActionType action) {
        Request<String> request = new Request<>(action, null, "{}");
        request.setRequestId("req-" + action);
        return router.route(request, null);
    }

    @Test
    void rejectsUserRequestsWhileMaintenanceIsOn() throws Exception {
        MaintenanceMode maintenance = MaintenanceMode.inMemory();
        RequestRouter router = new RequestRouter(new ClientConnectionManager(), null, new AudioRelayServer(0));
        router.setMaintenanceMode(maintenance);

        Response<String> before = send(router, ActionType.LOGIN);
        assertNotEquals("Hệ thống đang bảo trì", before.getMessage());

        maintenance.enable("đang khôi phục dữ liệu", "admin");
        for (ActionType action : new ActionType[]{ActionType.LOGIN, ActionType.REGISTER, ActionType.RESUME_SESSION}) {
            Response<String> refused = send(router, action);
            assertEquals(StatusCode.SERVER_ERROR, refused.getStatusCode(), action.name());
            assertTrue(refused.getMessage().startsWith("Hệ thống đang bảo trì: đang khôi phục dữ liệu"),
                    refused.getMessage());
        }
        assertNotEquals(StatusCode.SERVER_ERROR, send(router, ActionType.PING).getStatusCode(),
                "PING vẫn trả lời để Client biết Server còn sống");

        maintenance.disable();
        assertTrue(send(router, ActionType.LOGIN).getMessage() == null
                || !send(router, ActionType.LOGIN).getMessage().startsWith("Hệ thống đang bảo trì"));
    }
}
