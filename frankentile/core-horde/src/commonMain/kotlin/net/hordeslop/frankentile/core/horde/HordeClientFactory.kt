// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.horde

import io.ktor.client.HttpClient

/** Creates a Ktor [HttpClient] using the platform's configured engine (OkHttp / Darwin / JS). */
fun createDefaultHordeHttpClient(): HttpClient = HttpClient()
