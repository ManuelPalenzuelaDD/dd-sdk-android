/*
 * Unless explicitly stated otherwise all files in this repository are licensed under the Apache License Version 2.0.
 * This product includes software developed at Datadog (https://www.datadoghq.com/).
 * Copyright 2016-Present Datadog, Inc.
 */

package com.datadog.android.rum.internal.net

import android.util.Base64
import com.datadog.android.api.InternalLogger
import com.datadog.android.api.instrumentation.network.HttpRequestInfo
import com.datadog.android.internal.network.GraphQLHeaders
import com.datadog.android.rum.RumAttributes
import com.datadog.android.rum.utils.forge.Configurator
import fr.xgouchet.elmyr.annotation.StringForgery
import fr.xgouchet.elmyr.junit5.ForgeConfiguration
import fr.xgouchet.elmyr.junit5.ForgeExtension
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.Extensions
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.junit.jupiter.MockitoSettings
import org.mockito.quality.Strictness

@Extensions(
    ExtendWith(MockitoExtension::class),
    ExtendWith(ForgeExtension::class)
)
@MockitoSettings(strictness = Strictness.LENIENT)
@ForgeConfiguration(Configurator::class)
internal class GraphQLExtractorTest {

    @Mock
    lateinit var mockInternalLogger: InternalLogger

    lateinit var testedExtractor: GraphQLExtractor

    @BeforeEach
    fun `set up`() {
        testedExtractor = GraphQLExtractor()
    }

    // region extractGraphQLAttributes

    @Test
    fun `M return all attributes W extractGraphQLAttributes() {all headers present}`(
        @StringForgery fakeGraphQLName: String,
        @StringForgery fakeGraphQLType: String,
        @StringForgery fakeGraphQLVariables: String,
        @StringForgery fakeGraphQLPayload: String
    ) {
        // Given
        val requestInfo = buildRequestInfo(
            mapOf(
                GraphQLHeaders.DD_GRAPHQL_NAME_HEADER.headerValue to fakeGraphQLName.toBase64(),
                GraphQLHeaders.DD_GRAPHQL_TYPE_HEADER.headerValue to fakeGraphQLType.toBase64(),
                GraphQLHeaders.DD_GRAPHQL_VARIABLES_HEADER.headerValue to fakeGraphQLVariables.toBase64(),
                GraphQLHeaders.DD_GRAPHQL_PAYLOAD_HEADER.headerValue to fakeGraphQLPayload.toBase64()
            )
        )

        // When
        val result = testedExtractor.extractGraphQLAttributes(requestInfo)

        // Then
        assertThat(result).containsEntry(RumAttributes.GRAPHQL_OPERATION_NAME, fakeGraphQLName)
        assertThat(result).containsEntry(RumAttributes.GRAPHQL_OPERATION_TYPE, fakeGraphQLType)
        assertThat(result).containsEntry(RumAttributes.GRAPHQL_VARIABLES, fakeGraphQLVariables)
        assertThat(result).containsEntry(RumAttributes.GRAPHQL_PAYLOAD, fakeGraphQLPayload)
        assertThat(result).hasSize(4)
    }

    @Test
    fun `M return partial attributes W extractGraphQLAttributes() {partial headers}`(
        @StringForgery fakeGraphQLName: String
    ) {
        // Given
        val requestInfo = buildRequestInfo(
            mapOf(
                GraphQLHeaders.DD_GRAPHQL_NAME_HEADER.headerValue to fakeGraphQLName.toBase64()
            )
        )

        // When
        val result = testedExtractor.extractGraphQLAttributes(requestInfo)

        // Then
        assertThat(result).containsEntry(RumAttributes.GRAPHQL_OPERATION_NAME, fakeGraphQLName)
        assertThat(result).hasSize(1)
    }

    @Test
    fun `M return empty map W extractGraphQLAttributes() {no headers}`() {
        // Given
        val requestInfo = buildRequestInfo(emptyMap())

        // When
        val result = testedExtractor.extractGraphQLAttributes(requestInfo)

        // Then
        assertThat(result).isEmpty()
    }

    @Test
    fun `M return null values W extractGraphQLAttributes() {invalid base64}`() {
        // Given
        val requestInfo = buildRequestInfo(
            mapOf(
                GraphQLHeaders.DD_GRAPHQL_NAME_HEADER.headerValue to "!!!invalid-base64!!!"
            )
        )

        // When
        val result = testedExtractor.extractGraphQLAttributes(requestInfo)

        // Then
        assertThat(result).containsEntry(RumAttributes.GRAPHQL_OPERATION_NAME, null)
        assertThat(result).hasSize(1)
    }

    // endregion

    // region extractGraphQLErrors

    @Test
    fun `M return errors JSON W extractGraphQLErrors() {response with errors}`() {
        // Given
        val body =
            """{"data":null,"errors":[{"message":"Something went wrong","locations":[{"line":1,"column":1}]}]}"""

        // When
        val result = testedExtractor.extractGraphQLErrors(mockInternalLogger, "application/json", body)

        // Then
        assertThat(result).isNotNull
        assertThat(result).contains("Something went wrong")
    }

    @Test
    fun `M return null W extractGraphQLErrors() {empty errors array}`() {
        // Given
        val body = """{"data":{"user":{"name":"John"}},"errors":[]}"""

        // When
        val result = testedExtractor.extractGraphQLErrors(mockInternalLogger, "application/json", body)

        // Then
        assertThat(result).isNull()
    }

    @Test
    fun `M return null W extractGraphQLErrors() {no errors key}`() {
        // Given
        val body = """{"data":{"user":{"name":"John"}}}"""

        // When
        val result = testedExtractor.extractGraphQLErrors(mockInternalLogger, "application/json", body)

        // Then
        assertThat(result).isNull()
    }

    @Test
    fun `M return null W extractGraphQLErrors() {non-JSON content type}`() {
        // Given
        val body = """{"errors":[{"message":"err"}]}"""

        // When
        val result = testedExtractor.extractGraphQLErrors(mockInternalLogger, "text/html", body)

        // Then
        assertThat(result).isNull()
    }

    @Test
    fun `M return errors JSON W extractGraphQLErrors() {graphql+json content type}`() {
        // Given
        val body = """{"errors":[{"message":"err"}]}"""

        // When
        val result = testedExtractor.extractGraphQLErrors(mockInternalLogger, "application/graphql+json", body)

        // Then
        assertThat(result).isNotNull
        assertThat(result).contains("err")
    }

    @Test
    fun `M return errors JSON W extractGraphQLErrors() {graphql-response+json content type}`() {
        // Given
        val body = """{"errors":[{"message":"err"}]}"""

        // When
        val result = testedExtractor.extractGraphQLErrors(
            mockInternalLogger,
            "application/graphql-response+json",
            body
        )

        // Then
        assertThat(result).isNotNull
        assertThat(result).contains("err")
    }

    @Test
    fun `M normalize extensions code W extractGraphQLErrors() {extensions code without top-level code}`() {
        // Given
        val body = """{"errors":[{"message":"Unauthorized","extensions":{"code":"UNAUTHENTICATED"}}]}"""

        // When
        val result = testedExtractor.extractGraphQLErrors(mockInternalLogger, "application/json", body)

        // Then
        assertThat(result).isNotNull
        assertThat(result).contains("\"code\"")
        assertThat(result).contains("UNAUTHENTICATED")
    }

    @Test
    fun `M preserve top-level code W extractGraphQLErrors() {both code and extensions code}`() {
        // Given
        val body = """{"errors":[{"message":"err","code":"TOP_LEVEL","extensions":{"code":"EXT_CODE"}}]}"""

        // When
        val result = testedExtractor.extractGraphQLErrors(mockInternalLogger, "application/json", body)

        // Then
        assertThat(result).isNotNull
        assertThat(result).contains("TOP_LEVEL")
    }

    @Test
    fun `M return null W extractGraphQLErrors() {invalid JSON}`() {
        // Given
        val body = "this is not json"

        // When
        val result = testedExtractor.extractGraphQLErrors(mockInternalLogger, "application/json", body)

        // Then
        assertThat(result).isNull()
    }

    @Test
    fun `M return null W extractGraphQLErrors() {null body}`() {
        // When
        val result = testedExtractor.extractGraphQLErrors(mockInternalLogger, "application/json", null)

        // Then
        assertThat(result).isNull()
    }

    // endregion

    // region private helpers

    private fun buildRequestInfo(headers: Map<String, String>): HttpRequestInfo {
        return object : HttpRequestInfo {
            override val url: String = "https://example.com/graphql"
            override val headers: Map<String, List<String>> = headers.mapValues { listOf(it.value) }
            override val contentType: String? = null
            override val method: String = "POST"
            override fun contentLength(): Long? = null
        }
    }

    private fun String.toBase64(): String {
        val bytes = this.toByteArray(Charsets.UTF_8)
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    // endregion
}
