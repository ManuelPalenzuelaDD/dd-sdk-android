/*
 * Unless explicitly stated otherwise all files in this repository are licensed under the Apache License Version 2.0.
 * This product includes software developed at Datadog (https://www.datadoghq.com/).
 * Copyright 2016-Present Datadog, Inc.
 */

package com.datadog.android.sdk.integration.network.tests

import com.datadog.android.internal.network.HttpSpec
import com.datadog.android.okhttp.configureDatadogInstrumentation
import com.datadog.android.rum.ExperimentalRumApi
import com.datadog.android.rum.configuration.RumNetworkInstrumentationConfiguration
import com.datadog.android.sdk.integration.network.rules.NetworkInstrumentationTestRule
import com.datadog.android.sdk.integration.network.utils.NetworkTestConfig
import com.datadog.android.sdk.integration.network.utils.NetworkTestConfig.asyncTest
import com.datadog.android.sdk.integration.network.wrappers.HttpTestClientWrapper
import com.datadog.android.trace.ApmNetworkInstrumentationConfiguration
import com.datadog.android.trace.ExperimentalTraceApi
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import fr.xgouchet.elmyr.Forge
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/**
 * Integration test verifying that custom interceptor headers are not lost
 * when using [configureDatadogInstrumentation].
 *
 * Creates an OkHttpClient with custom app and network interceptors that add headers,
 * then verifies those headers arrive at the server.
 */
@OptIn(ExperimentalTraceApi::class, ExperimentalRumApi::class)
@RunWith(JUnit4::class)
internal class CustomInterceptorHeaderPreservationTest {

    @get:Rule
    val networkRule = NetworkInstrumentationTestRule()

    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val request = chain.request().newBuilder()
                    .addHeader(APP_INTERCEPTOR_HEADER, APP_INTERCEPTOR_VALUE)
                    .build()
                chain.proceed(request)
            })
            .addNetworkInterceptor(Interceptor { chain ->
                val request = chain.request().newBuilder()
                    .addHeader(NETWORK_INTERCEPTOR_HEADER, NETWORK_INTERCEPTOR_VALUE)
                    .build()
                chain.proceed(request)
            })
            .configureDatadogInstrumentation(
                rumInstrumentationConfiguration = RumNetworkInstrumentationConfiguration(),
                apmInstrumentationConfiguration = ApmNetworkInstrumentationConfiguration(
                    HttpTestClientWrapper.tracedHosts
                ).setTraceSampleRate(100f)
            )
            .build()
    }

    @After
    fun tearDown() {
        client.dispatcher.executorService.shutdown()
    }

    @Test
    fun customAppInterceptorHeadersMustBePreserved(
        forge: Forge
    ) = asyncTest {
        // Given
        val method = forge.anElementFrom(HttpSpec.Method.values())
        val body = NetworkTestConfig.Body.forMethod(method)
        val url = NetworkTestConfig.Endpoint.forMethod(method)
        val request = Request.Builder()
            .url(networkRule.baseUrl + url)
            .method(method, body?.toByteArray()?.toRequestBody(null))
            .build()

        // When
        val response = client.newCall(request).execute()

        // Then
        assertThat(response.code).isEqualTo(HttpSpec.StatusCode.OK)
        parseEchoedHeaders(response.body?.string()).let { echoedHeaders ->
            assertThat(echoedHeaders).containsKey(APP_INTERCEPTOR_HEADER.lowercase())
            assertThat(echoedHeaders[APP_INTERCEPTOR_HEADER.lowercase()])
                .isEqualTo(APP_INTERCEPTOR_VALUE)
        }

    }

    @Test
    fun customNetworkInterceptorHeadersMustBePreserved() = asyncTest {
        // Given
        val url = NetworkTestConfig.Endpoint.forMethod(HttpSpec.Method.GET)
        val request = Request.Builder()
            .url(networkRule.baseUrl + url)
            .get()
            .build()

        // When
        val response = client.newCall(request).execute()

        // Then
        assertThat(response.code).isEqualTo(HttpSpec.StatusCode.OK)
        val echoedHeaders = parseEchoedHeaders(response.body?.string())
        assertThat(echoedHeaders).containsKey(NETWORK_INTERCEPTOR_HEADER.lowercase())
        assertThat(echoedHeaders[NETWORK_INTERCEPTOR_HEADER.lowercase()])
            .isEqualTo(NETWORK_INTERCEPTOR_VALUE)
    }

    @Test
    fun bothCustomAndTracingHeadersMustBePreserved() = asyncTest {
        // Given
        val url = NetworkTestConfig.Endpoint.forMethod(HttpSpec.Method.POST)
        val request = Request.Builder()
            .url(networkRule.baseUrl + url)
            .post("{\"test\":true}".toRequestBody(HttpSpec.ContentType.APPLICATION_JSON.toMediaType()))
            .build()

        // When
        val response = client.newCall(request).execute()

        // Then
        assertThat(response.code).isEqualTo(HttpSpec.StatusCode.OK)
        val echoedHeaders = parseEchoedHeaders(response.body?.string())

        // Custom headers preserved
        assertThat(echoedHeaders).containsKey(APP_INTERCEPTOR_HEADER.lowercase())
        assertThat(echoedHeaders).containsKey(NETWORK_INTERCEPTOR_HEADER.lowercase())

        // Datadog tracing headers injected
        assertThat(echoedHeaders).containsKey(DATADOG_TRACE_ID_HEADER)
        assertThat(echoedHeaders).containsKey(DATADOG_PARENT_ID_HEADER)
    }


    companion object {
        private const val APP_INTERCEPTOR_HEADER = "X-Custom-App-Header"
        private const val APP_INTERCEPTOR_VALUE = "app-interceptor-value"
        private const val NETWORK_INTERCEPTOR_HEADER = "X-Custom-Network-Header"
        private const val NETWORK_INTERCEPTOR_VALUE = "network-interceptor-value"
        private const val DATADOG_TRACE_ID_HEADER = "x-datadog-trace-id"
        private const val DATADOG_PARENT_ID_HEADER = "x-datadog-parent-id"

        private fun parseEchoedHeaders(responseBody: String?): Map<String, String> {
            if (responseBody == null) return emptyMap()
            val type = object : TypeToken<Map<String, Any?>>() {}.type
            val parsed: Map<String, Any?> = Gson().fromJson(responseBody, type)
            @Suppress("UNCHECKED_CAST")
            return (parsed["headers"] as? Map<String, String>).orEmpty()
        }
    }
}
