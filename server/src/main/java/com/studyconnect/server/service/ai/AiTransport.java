package com.studyconnect.server.service.ai;

import com.google.gson.JsonObject;

import java.time.Duration;


public interface AiTransport {




    JsonObject post(String url, JsonObject body, Duration timeout, Cancellation cancellation) throws AiException;
}
