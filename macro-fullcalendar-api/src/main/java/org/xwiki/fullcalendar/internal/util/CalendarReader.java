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
import java.io.InputStream;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URL;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.apache.commons.io.input.BoundedInputStream;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xwiki.stability.Unstable;

import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.web.Utils;

import net.fortuna.ical4j.data.CalendarBuilder;
import net.fortuna.ical4j.data.ParserException;
import net.fortuna.ical4j.model.Calendar;
import net.fortuna.ical4j.model.TimeZone;
import net.fortuna.ical4j.model.component.CalendarComponent;
import net.fortuna.ical4j.model.component.VTimeZone;
import net.fortuna.ical4j.util.CompatibilityHints;

import static com.xpn.xwiki.plugin.fileupload.FileUploadPlugin.UPLOAD_DEFAULT_MAXSIZE;
import static com.xpn.xwiki.plugin.fileupload.FileUploadPlugin.UPLOAD_MAXSIZE_PARAMETER;

/**
 * Importer helper class used to process a {@link Calendar} from a URL or a file.
 *
 * @version $Id$
 * @since 2.4.0
 */
@Unstable
public class CalendarReader
{
    private static final Logger LOGGER = LoggerFactory.getLogger(CalendarReader.class);

    // Same limit and system property as HttpURLConnection's own redirect handling.
    private static final int MAX_REDIRECTS = Integer.getInteger("http.maxRedirects", 20);

    private static final int TIMEOUT_MS = 10_000;

    private static final int IPV6_ULA_MASK = 0xfe;

    private static final int IPV6_ULA_PREFIX = 0xfc;

    private Calendar calendar;

    private CalendarBuilder builder;

    /**
     * Read the {@link Calendar} from a given URL.
     *
     * @param iCalURL the String representation of an iCal URL.
     * @throws Exception if the retrieval of the iCal fails or if it contains malformed dates.
     */
    public CalendarReader(URL iCalURL) throws Exception
    {
        this(iCalURL, List.of());
    }

    /**
     * Read the {@link Calendar} from a given URL.
     *
     * @param iCalURL the String representation of an iCal URL.
     * @param trustedDomains the domains (and their subdomains) allowed to resolve to private network addresses
     * @throws Exception if the retrieval of the iCal fails or if it contains malformed dates.
     * @since 2.5.6
     */
    public CalendarReader(URL iCalURL, List<String> trustedDomains) throws Exception
    {
        builder = new CalendarBuilder();
        this.calendar = getCalendarFromURL(iCalURL, builder, trustedDomains);
    }

    /**
     * Read the {@link Calendar} from a file as a byte array.
     *
     * @param iCalFile content of an iCal file.
     * @throws Exception if the file format is incorrect, or if it contains malformed dates.
     */
    public CalendarReader(byte[] iCalFile) throws Exception
    {
        builder = new CalendarBuilder();
        this.processCalendarFromFile(iCalFile);
    }

    /**
     * Get the calendar events.
     *
     * @return a {@link List} with the calendar events.
     */
    public List<CalendarComponent> getEvents()
    {
        return calendar.getComponents(net.fortuna.ical4j.model.Component.VEVENT);
    }

    /**
     * Get the calendar {@link TimeZone}.
     *
     * @return the {@link TimeZone} of the calendar.
     * @deprecated Use {@link #getZoneId()} instead, because it has checks for more aliases. Otherwise, this function
     *     might throw {@link DateTimeException} for some valid aliases, like `W. European Standard Time`.
     */
    @Deprecated(since = "2.5.1")
    public TimeZone getTimeZone()
    {
        String timeZoneValue = getTimeZoneValue(calendar);
        return builder.getRegistry().getTimeZone(timeZoneValue);
    }

    /**
     * Get the calendar {@link ZoneId}.
     *
     * @return the {@link ZoneId} of the calendar.
     * @since 2.5.1
     */
    public ZoneId getZoneId()
    {
        String timeZoneValue = getTimeZoneValue(calendar);
        try {
            return builder.getRegistry().getZoneId(timeZoneValue);
        } catch (DateTimeException e) {
            LOGGER.debug("Failed to get the time zone for [{}] from the ZoneId registry. Cause: [{}]", timeZoneValue,
                ExceptionUtils.getRootCauseMessage(e));
            // We need this fallback because the registries for ZoneId and TimeZone are different, and some ids might be
            // found in one registry and not the other.
            return builder.getRegistry().getTimeZone(timeZoneValue).toZoneId();
        }
    }

    private void processCalendarFromFile(byte[] iCalFile) throws Exception
    {
        String importedFileContent = new String(iCalFile);
        StringReader stringReader = new StringReader(importedFileContent);
        this.calendar = builder.build(stringReader);
    }

    private Calendar getCalendarFromURL(URL iCalURL, CalendarBuilder builder, List<String> trustedDomains)
        throws Exception
    {
        CompatibilityHints.setHintEnabled(CompatibilityHints.KEY_RELAXED_PARSING, true);

        HttpURLConnection connection = connect(iCalURL, trustedDomains);
        long maxSize = getMaxSize();
        // A calendar larger than the limit is cut, which makes the parser fail.
        try (InputStream is = new BoundedInputStream(connection.getInputStream(), maxSize)) {
            Calendar calendarFromURL = builder.build(is);
            LOGGER.debug("Calendar: {}", calendarFromURL);
            return calendarFromURL;
        } catch (ParserException e) {
            // Don't return the parser error: it quotes the content of the resource, which may not be a calendar.
            LOGGER.error("Failed to parse the calendar at [{}].", iCalURL, e);
            throw new IOException(
                String.format("The resource is not an iCalendar file, or is larger than %d bytes.", maxSize));
        }
    }

    /**
     * Same limit as file uploads. This class is not a component, so the context is looked up statically.
     */
    private static long getMaxSize()
    {
        try {
            XWikiContext xcontext = Utils.getContext();
            if (xcontext != null) {
                return xcontext.getWiki().getSpacePreferenceAsLong(UPLOAD_MAXSIZE_PARAMETER, UPLOAD_DEFAULT_MAXSIZE,
                    xcontext);
            }
        } catch (RuntimeException e) {
            // No component manager or no wiki in the context (e.g. in unit tests).
            LOGGER.warn("Failed to read [{}], using the default. Cause: [{}]", UPLOAD_MAXSIZE_PARAMETER,
                ExceptionUtils.getRootCauseMessage(e));
        }
        return UPLOAD_DEFAULT_MAXSIZE;
    }

    /**
     * Follow the redirects by hand, so that each target is checked.
     */
    private static HttpURLConnection connect(URL iCalURL, List<String> trustedDomains) throws IOException
    {
        URL url = iCalURL;
        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            checkURL(url, trustedDomains);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            String location = connection.getHeaderField("Location");
            if (connection.getResponseCode() / 100 != 3 || location == null) {
                return connection;
            }
            connection.disconnect();
            url = new URL(url, location);
        }
        throw new IOException("Too many redirects.");
    }

    // The host is resolved here and again when connecting, so DNS rebinding can still get past this check.
    private static void checkURL(URL url, List<String> trustedDomains) throws IOException
    {
        String protocol = url.getProtocol();
        if (!"http".equals(protocol) && !"https".equals(protocol)) {
            throw new IOException(String.format("Unsupported protocol [%s].", protocol));
        }
        boolean trusted = isTrustedDomain(url.getHost(), trustedDomains);
        for (InetAddress address : InetAddress.getAllByName(url.getHost())) {
            if (isLocalAddress(address) || (!trusted && isPrivateAddress(address))) {
                throw new IOException(String.format("Access to host [%s] is not allowed.", url.getHost()));
            }
        }
    }

    /**
     * Same matching as XWiki's trusted domains: a domain also trusts its subdomains.
     */
    private static boolean isTrustedDomain(String host, List<String> trustedDomains)
    {
        return trustedDomains.stream().anyMatch(
            domain -> StringUtils.equalsIgnoreCase(host, domain) || StringUtils.endsWithIgnoreCase(host, '.' + domain));
    }

    /**
     * The XWiki server itself and the cloud metadata services (link-local): never allowed, even for trusted domains.
     */
    private static boolean isLocalAddress(InetAddress address)
    {
        return address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
            || address.isMulticastAddress();
    }

    /**
     * Private networks: allowed only for trusted domains, so that intranet calendars keep working.
     */
    private static boolean isPrivateAddress(InetAddress address)
    {
        // IPv6 unique local addresses (fc00::/7) are not covered by isSiteLocalAddress.
        return address.isSiteLocalAddress()
            || address instanceof Inet6Address && (address.getAddress()[0] & IPV6_ULA_MASK) == IPV6_ULA_PREFIX;
    }

    private String getTimeZoneValue(Calendar calendar)
    {
        // Some calendars rely on X-WR-TIMEZONE property from the main component for defining the timeZone.
        String timeZoneValue = getCalendarValue(calendar, "X-WR-TIMEZONE");
        if (timeZoneValue.isEmpty()) {
            // Some calendars rely on TZID property from the VTIMEZONE component for defining the timeZone.
            Optional<VTimeZone> vTimeZoneOptional = calendar.getComponent(net.fortuna.ical4j.model.Component.VTIMEZONE);
            if (vTimeZoneOptional.isPresent()) {
                VTimeZone vTimeZone = vTimeZoneOptional.get();
                timeZoneValue = vTimeZone.getTimeZoneId() == null ? "" : vTimeZone.getTimeZoneId().getValue();
            }
        }
        if (timeZoneValue.isEmpty()) {
            // In case no time zone was found in the calendar, set the system time zone as a fallback.
            timeZoneValue = java.util.TimeZone.getDefault().getID();
        }
        return timeZoneValue;
    }

    private String getCalendarValue(Calendar calendar, String propName)
    {
        return calendar.getProperty(propName).isPresent() ? calendar.getProperty(propName).get().getValue() : "";
    }
}
