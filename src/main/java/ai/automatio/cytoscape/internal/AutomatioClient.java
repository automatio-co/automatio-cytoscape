// Copyright (c) 2027 Automatio OÜ
// SPDX-License-Identifier: MIT

package ai.automatio.cytoscape.internal;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.cytoscape.io.util.StreamUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Starts a question at automatio.ai and reads its answer, with Cytoscape's proxy settings. */
class AutomatioClient {

    sealed interface Reply {

        record Running(String jobId) implements Reply {}

        record Done(String jobId, String answer, int credits) implements Reply {}

        record Failed(String text) implements Reply {}

        /** Nothing is decided yet, the same call can be repeated. */
        record Later(String text) implements Reply {}
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(AutomatioClient.class);
    private static final Gson GSON = new Gson();
    private static final String URL = "https://automatio.ai/api/v1/agent";

    private final StreamUtil streams;

    AutomatioClient(StreamUtil streams) {
        this.streams = streams;
    }

    /** The server answers a repeated id with the job it already started, so nothing runs twice. */
    Reply start(String key, String id, String goal) {
        return send(URL, key, GSON.toJson(Map.of("goal", goal, "idempotencyKey", id)));
    }

    Reply read(String key, String jobId) {
        return send(URL + "/" + jobId, key, null);
    }

    private Reply send(String url, String key, String body) {
        try {
            HttpURLConnection connection =
                    (HttpURLConnection) streams.getURLConnection(new URL(url));
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(60_000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("Authorization", "Bearer " + key);
            connection.setRequestProperty("Accept", "application/json");
            if (body != null) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = connection.getResponseCode();
            try (InputStream in =
                    status < 400 ? connection.getInputStream() : connection.getErrorStream()) {
                String answer =
                        in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
                return parse(status, answer);
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to reach automatio.ai: {}", e.toString());
            return new Reply.Later("Cytoscape could not reach automatio.ai and tries again.");
        }
    }

    static Reply parse(int status, String body) {
        switch (status) {
            case 401:
                return new Reply.Failed(
                        "The API key is wrong or was deleted. Enter another one in the settings.");
            case 402:
                return new Reply.Failed("The Automatio account has no credits left.");
            case 403:
                return new Reply.Failed(
                        "This API key may not start the agent. Make one with \"Agent runs\""
                                + " ticked.");
            case 429:
                return new Reply.Later(
                        "automatio.ai received too many requests. Cytoscape tries again.");
            default:
                break;
        }
        if (status >= 400 && status < 500) {
            return new Reply.Failed("automatio.ai refused the question (" + status + ").");
        }
        JsonObject job = status >= 200 && status < 300 ? toJson(body) : null;
        String jobId = job == null ? "" : text(job, "jobId");
        if (jobId.isEmpty()) {
            return new Reply.Later(
                    "automatio.ai has a problem (" + status + "). Cytoscape tries again.");
        }
        String state = text(job, "status");
        switch (state) {
            case "running":
                return new Reply.Running(jobId);
            case "completed":
                String answer = text(job, "result");
                return new Reply.Done(
                        jobId,
                        answer.isEmpty() ? text(job, "resultWithheld") : answer,
                        job.has("creditsSpent") ? job.get("creditsSpent").getAsInt() : 0);
            default:
                String error = text(job, "error");
                return new Reply.Failed("The agent stopped: " + (error.isEmpty() ? state : error));
        }
    }

    private static String text(JsonObject job, String name) {
        return job.has(name) && job.get(name).isJsonPrimitive() ? job.get(name).getAsString() : "";
    }

    private static JsonObject toJson(String body) {
        try {
            return GSON.fromJson(body, JsonObject.class);
        } catch (JsonParseException e) {
            return null;
        }
    }
}
