package io.quarkus.vertx.http.runtime;

import static io.quarkus.runtime.configuration.ConverterSupport.DEFAULT_QUARKUS_CONVERTER_PRIORITY;
import static io.quarkus.vertx.http.runtime.TrustedProxyCheck.createNewIpCheck;

import java.net.InetAddress;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;

import jakarta.annotation.Priority;

import org.eclipse.microprofile.config.spi.Converter;

import io.quarkus.runtime.configuration.CidrAddressConverter;
import io.quarkus.runtime.configuration.InetSocketAddressConverter;

/**
 * Converts proxy address into {@link TrustedProxyCheck.TrustedProxyCheckPart}.
 */
@Priority(DEFAULT_QUARKUS_CONVERTER_PRIORITY)
public final class TrustedProxyCheckPartConverter implements Converter<TrustedProxyCheck.TrustedProxyCheckPart> {

    private static final Pattern CIDR_PATTERN = Pattern.compile(".+\\/\\d+");

    @Override
    public TrustedProxyCheck.TrustedProxyCheckPart convert(String proxyAddress) {
        if (proxyAddress.contains("%")) {
            // only the address is compared, the zone would not limit the trust to one network interface
            throw new IllegalArgumentException(
                    "Trusted proxy address '" + proxyAddress + "' is not valid, an IPv6 zone is not supported");
        }
        if (CIDR_PATTERN.matcher(proxyAddress).matches()) {
            final var cidrAddress = new CidrAddressConverter().convert(proxyAddress);
            return new TrustedProxyCheck.TrustedProxyCheckPart(new BiPredicate<>() {
                @Override
                public boolean test(InetAddress proxyIP, Integer proxyPort) {
                    return cidrAddress.matches(proxyIP);
                }
            });
        } else {
            if ("localhost".equals(proxyAddress)) {
                // prevents unnecessary localhost lookup, also default DNS does not know localhost
                proxyAddress = "127.0.0.1";
            }
            if (proxyAddress.indexOf(':') != proxyAddress.lastIndexOf(':') && !proxyAddress.trim().startsWith("[")) {
                // the last group of an IPv6 address without brackets could also be the port
                throw invalidIPv6Address(proxyAddress);
            }
            final var inetSocketAddress = new InetSocketAddressConverter().convert(proxyAddress);
            final boolean useHostName = inetSocketAddress.isUnresolved() || inetSocketAddress.getAddress() == null;
            if (useHostName) {
                if (inetSocketAddress.getHostName().contains(":")) {
                    throw invalidIPv6Address(proxyAddress);
                }
                return new TrustedProxyCheck.TrustedProxyCheckPart(inetSocketAddress.getHostName(),
                        inetSocketAddress.getPort());
            } else {
                return new TrustedProxyCheck.TrustedProxyCheckPart(
                        createNewIpCheck(inetSocketAddress.getAddress(), inetSocketAddress.getPort()));
            }
        }
    }

    private static IllegalArgumentException invalidIPv6Address(String proxyAddress) {
        return new IllegalArgumentException("Trusted proxy address '" + proxyAddress + "' is not valid, "
                + "an IPv6 address must be enclosed in square brackets, for example '[::1]' or '[::1]:8080'");
    }

}
