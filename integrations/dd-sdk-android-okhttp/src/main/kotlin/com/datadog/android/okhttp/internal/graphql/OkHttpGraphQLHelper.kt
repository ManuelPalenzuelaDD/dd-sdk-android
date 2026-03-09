/*
 * Unless explicitly stated otherwise all files in this repository are licensed under the Apache License Version 2.0.
 * This product includes software developed at Datadog (https://www.datadoghq.com/).
 * Copyright 2016-Present Datadog, Inc.
 */

package com.datadog.android.okhttp.internal.graphql

import com.datadog.android.api.InternalLogger
import com.datadog.android.internal.network.GraphQLHeaders
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

internal class OkHttpGraphQLHelper {

    internal fun hasGraphQLHeaders(headers: Headers): Boolean =
        GraphQLHeaders.values().any { headers[it.headerValue] != null }

    fun wrapChainWithoutDDHeaders(
        internalLogger: InternalLogger,
        originalChain: Interceptor.Chain
    ): Interceptor.Chain {
        return if (hasGraphQLHeaders(originalChain.request().headers)) {
            object : Interceptor.Chain by originalChain {
                override fun proceed(request: Request): Response {
                    return try {
                        val cleanedRequest = request.newBuilder().apply {
                            removeGraphQLHeaders(this)
                        }.build()
                        return originalChain.proceed(cleanedRequest)
                    } catch (e: IllegalStateException) {
                        internalLogger.log(
                            level = InternalLogger.Level.WARN,
                            target = InternalLogger.Target.MAINTAINER,
                            messageBuilder = { ERROR_FAILED_BUILD_REQUEST },
                            throwable = e
                        )
                        originalChain.proceed(request) // fallback to the original request
                    } catch (e: IOException) {
                        internalLogger.log(
                            level = InternalLogger.Level.WARN,
                            target = InternalLogger.Target.MAINTAINER,
                            messageBuilder = { ERROR_FAILED_BUILD_REQUEST },
                            throwable = e
                        )
                        originalChain.proceed(request) // fallback to the original request
                    }
                }
            }
        } else {
            originalChain
        }
    }

    private fun removeGraphQLHeaders(requestBuilder: Request.Builder) {
        GraphQLHeaders.values().forEach { requestBuilder.removeHeader(it.headerValue) }
    }

    internal companion object {
        internal const val ERROR_FAILED_BUILD_REQUEST =
            "Failed to build interceptor chain after removing DD headers. Falling back to original chain."
    }
}
