/*
 * Unless explicitly stated otherwise all files in this repository are licensed under the Apache License Version 2.0.
 * This product includes software developed at Datadog (https://www.datadoghq.com/).
 * Copyright 2016-Present Datadog, Inc.
 */

package com.datadog.android.okhttp.internal.graphql

import android.util.Base64
import com.datadog.android.api.InternalLogger
import com.datadog.android.internal.network.GraphQLHeaders
import com.datadog.tools.unit.forge.BaseConfigurator
import fr.xgouchet.elmyr.annotation.StringForgery
import fr.xgouchet.elmyr.junit5.ForgeConfiguration
import fr.xgouchet.elmyr.junit5.ForgeExtension
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.Extensions
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.junit.jupiter.MockitoSettings
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.mockito.quality.Strictness

@Extensions(
    ExtendWith(MockitoExtension::class),
    ExtendWith(ForgeExtension::class)
)
@MockitoSettings(strictness = Strictness.LENIENT)
@ForgeConfiguration(BaseConfigurator::class)
internal class OkHttpGraphQLHelperTest {

    @Mock
    lateinit var mockInternalLogger: InternalLogger

    @Mock
    lateinit var mockChain: Interceptor.Chain

    lateinit var testedHelper: OkHttpGraphQLHelper

    @BeforeEach
    fun `set up`() {
        testedHelper = OkHttpGraphQLHelper()
    }

    // region wrapChainWithoutDDHeaders

    @Test
    fun `M strip GraphQL headers W wrapChainWithoutDDHeaders() {with DD headers}`(
        @StringForgery fakeGraphQLName: String,
        @StringForgery fakeUserAgent: String
    ) {
        // Given
        val request = Request.Builder()
            .url("https://example.com/graphql")
            .addHeader("User-Agent", fakeUserAgent)
            .addHeader(GraphQLHeaders.DD_GRAPHQL_NAME_HEADER.headerValue, fakeGraphQLName.toBase64())
            .build()
        val response = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_2)
            .code(200)
            .message("OK")
            .body("""{"data":{}}""".toResponseBody("application/json".toMediaType()))
            .build()

        whenever(mockChain.request()) doReturn request
        whenever(mockChain.proceed(any())) doReturn response

        // When
        val wrappedChain = testedHelper.wrapChainWithoutDDHeaders(mockInternalLogger, mockChain)
        wrappedChain.proceed(request)

        // Then
        val requestCaptor = argumentCaptor<Request>()
        verify(mockChain).proceed(requestCaptor.capture())
        val cleanedRequest = requestCaptor.firstValue
        assertThat(cleanedRequest.headers[GraphQLHeaders.DD_GRAPHQL_NAME_HEADER.headerValue]).isNull()
        assertThat(cleanedRequest.headers["User-Agent"]).isEqualTo(fakeUserAgent)
    }

    @Test
    fun `M return original chain W wrapChainWithoutDDHeaders() {without DD headers}`(
        @StringForgery fakeUserAgent: String
    ) {
        // Given
        val request = Request.Builder()
            .url("https://example.com/graphql")
            .addHeader("User-Agent", fakeUserAgent)
            .build()

        whenever(mockChain.request()) doReturn request

        // When
        val wrappedChain = testedHelper.wrapChainWithoutDDHeaders(mockInternalLogger, mockChain)

        // Then
        assertThat(wrappedChain).isSameAs(mockChain)
    }

    // endregion

    // region hasGraphQLHeaders

    @Test
    fun `M return true W hasGraphQLHeaders() {with any GraphQL header}`(
        @StringForgery fakeValue: String
    ) {
        // Given
        val request = Request.Builder()
            .url("https://example.com/graphql")
            .addHeader(GraphQLHeaders.DD_GRAPHQL_NAME_HEADER.headerValue, fakeValue)
            .build()

        // When
        val result = testedHelper.hasGraphQLHeaders(request.headers)

        // Then
        assertThat(result).isTrue()
    }

    @Test
    fun `M return false W hasGraphQLHeaders() {without GraphQL headers}`() {
        // Given
        val request = Request.Builder()
            .url("https://example.com/graphql")
            .addHeader("User-Agent", "test")
            .build()

        // When
        val result = testedHelper.hasGraphQLHeaders(request.headers)

        // Then
        assertThat(result).isFalse()
    }

    // endregion

    // region private helpers

    private fun String.toBase64(): String {
        val bytes = this.toByteArray(Charsets.UTF_8)
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    // endregion
}
