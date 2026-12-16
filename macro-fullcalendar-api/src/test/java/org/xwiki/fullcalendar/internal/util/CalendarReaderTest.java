/*
 * See the NOTICE file distributed with this work for additional
 * information regarding copyright ownership.
 *
 * This is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as
 * published by the Free Software Foundation; either version 2.1 of
 * the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this software; if not, write to the Free
 * Software Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA
 * 02110-1301 USA, or see the FSF site: http://www.fsf.org.
 */
package org.xwiki.fullcalendar.internal.util;

import java.io.IOException;
import java.net.URL;
import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit tests for {@link CalendarReader}.
 *
 * @version $Id$
 */
class CalendarReaderTest
{
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"file:///etc/passwd|Unsupported protocol [file].",
        "jar:file:///tmp/a.jar!/a.ics|Unsupported protocol [jar].",
        "http://127.0.0.1:8080/|Access to host [127.0.0.1] is not allowed.",
        "http://0.0.0.0/|Access to host [0.0.0.0] is not allowed.",
        "http://10.0.0.1/|Access to host [10.0.0.1] is not allowed.",
        "http://169.254.169.254/latest/meta-data/|Access to host [169.254.169.254] is not allowed.",
        "http://[::1]/|Access to host [[::1]] is not allowed.",
        "http://[fd00::1]/|Access to host [[fd00::1]] is not allowed.",
        "ftp://example.org/a.ics|Unsupported protocol [ftp].",
        "http://localhost/|Access to host [localhost] is not allowed.",
        "http://127.1/|Access to host [127.1] is not allowed.",
        "http://2130706433/|Access to host [2130706433] is not allowed.",
        "http://[::ffff:127.0.0.1]/|Access to host [[::ffff:127.0.0.1]] is not allowed.",
        "http://[fe80::1]/|Access to host [[fe80::1]] is not allowed.",
        "http://192.168.1.1/|Access to host [192.168.1.1] is not allowed.",
        "http://224.0.0.1/|Access to host [224.0.0.1] is not allowed."})
    void rejectsLocalResources(String url, String message)
    {
        IOException exception = assertThrows(IOException.class, () -> new CalendarReader(new URL(url), List.of()));
        assertEquals(message, exception.getMessage());
    }

    @ParameterizedTest
    @CsvSource({"http://localhost/, localhost", "http://127.0.0.1/, 127.0.0.1",
        "http://169.254.169.254/, 169.254.169.254"})
    void trustedDomainDoesNotAllowLocalAddress(String url, String trustedDomain)
    {
        IOException exception =
            assertThrows(IOException.class, () -> new CalendarReader(new URL(url), List.of(trustedDomain)));
        assertEquals(String.format("Access to host [%s] is not allowed.", trustedDomain), exception.getMessage());
    }
}
