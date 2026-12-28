/* Copyright (C) 2026 Griefed
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301
 * USA
 *
 * The full license can be found at https:github.com/Griefed/ServerPackCreator/blob/main/LICENSE
 */
package de.griefed.serverpackcreator.app.web

import jakarta.servlet.FilterChain
import jakarta.servlet.ServletInputStream
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.Part
import org.junit.jupiter.api.Assertions.fail
import java.io.BufferedReader
import java.util.Enumeration

/** Records whether, and with what, the rest of a filter chain was reached. */
internal class RecordingChain : FilterChain {
    var request: ServletRequest? = null
    var response: ServletResponse? = null

    override fun doFilter(request: ServletRequest, response: ServletResponse) {
        this.request = request
        this.response = response
    }
}

/** A request that fails the test as soon as anything reads its body or its parameters. */
internal class UntouchableRequest(delegate: HttpServletRequest) : HttpServletRequestWrapper(delegate) {
    override fun getInputStream(): ServletInputStream = fail("the body was read")
    override fun getReader(): BufferedReader = fail("the body was read")
    override fun getParameter(name: String?): String = fail("a parameter was read, which parses the body")
    override fun getParameterMap(): MutableMap<String, Array<String>> = fail("the parameters were read")
    override fun getParameterNames(): Enumeration<String> = fail("the parameters were read")
    override fun getParameterValues(name: String?): Array<String> = fail("a parameter was read")
    override fun getParts(): MutableCollection<Part> = fail("the multipart body was parsed")
    override fun getPart(name: String?): Part = fail("the multipart body was parsed")
}
