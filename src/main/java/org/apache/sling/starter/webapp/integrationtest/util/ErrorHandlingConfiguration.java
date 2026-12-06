/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.sling.starter.webapp.integrationtest.util;

import java.io.StringReader;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import org.apache.commons.httpclient.methods.GetMethod;
import org.apache.sling.commons.testing.integration.HttpTest;

/** Temporarily enables legacy error handling and restores the original Engine configuration. */
public class ErrorHandlingConfiguration extends HttpTest implements AutoCloseable {

    private static final String PID = "org.apache.sling.engine.impl.SlingMainServlet";
    private static final String PROPERTY = "enable.accept.header.check";
    private static final String CONFIG_URL = HTTP_BASE_URL + "/system/console/configMgr/" + PID;

    private final JsonObject originalProperties;
    private final String probeUrl = HTTP_BASE_URL + "/missing-error-handler-probe-" + UUID.randomUUID() + ".json";

    public ErrorHandlingConfiguration() throws Exception {
        setUp();
        try (JsonReader reader =
                Json.createReader(new StringReader(getContent(CONFIG_URL + ".json", CONTENT_TYPE_JSON)))) {
            if (reader.readArray().isEmpty()) {
                originalProperties = null;
            } else {
                originalProperties = JsonUtil.parseObject(
                                getContent(HTTP_BASE_URL + "/testing/GetConfigServlet.json/" + PID, CONTENT_TYPE_JSON))
                        .getJsonObject("properties");
            }
        }
    }

    public void useLegacyErrorHandling() throws Exception {
        Map<String, String> properties = new HashMap<>();
        properties.put("apply", "update");
        properties.put("propertylist", PROPERTY);
        properties.put(PROPERTY, "false");
        assertEquals("Updating Engine error handling configuration", 302, testClient.post(CONFIG_URL, properties));
        waitForErrorHandling(false);
    }

    @Override
    public void close() throws Exception {
        try {
            Map<String, String> properties = new HashMap<>();
            properties.put("apply", "true");
            if (originalProperties == null) {
                properties.put("delete", "true");
                assertEquals("Removing temporary Engine configuration", 200, testClient.post(CONFIG_URL, properties));
            } else {
                // Unchanged values stay in ConfigAdmin with their original types.
                properties.put("propertylist", String.join(",", originalProperties.keySet()));
                if (originalProperties.containsKey(PROPERTY)) {
                    properties.put(PROPERTY, originalProperties.getString(PROPERTY));
                }
                assertEquals("Restoring Engine configuration", 302, testClient.post(CONFIG_URL, properties));
            }
            waitForErrorHandling(
                    originalProperties == null || Boolean.parseBoolean(originalProperties.getString(PROPERTY, "true")));
        } finally {
            tearDown();
        }
    }

    private void waitForErrorHandling(boolean acceptHeaderCheck) throws Exception {
        long deadline = System.currentTimeMillis() + 10000;
        do {
            GetMethod get = new GetMethod(probeUrl);
            get.setRequestHeader("Accept", CONTENT_TYPE_JSON);
            try {
                assertEquals("Error-handler readiness probe", 404, httpClient.executeMethod(get));
                String body = get.getResponseBodyAsString();
                if (acceptHeaderCheck ? body.isEmpty() : !body.isEmpty()) {
                    return;
                }
            } finally {
                get.releaseConnection();
            }
            Thread.sleep(100);
        } while (System.currentTimeMillis() < deadline);
        fail("Engine did not apply " + PROPERTY + "=" + acceptHeaderCheck + " within 10 seconds");
    }
}
