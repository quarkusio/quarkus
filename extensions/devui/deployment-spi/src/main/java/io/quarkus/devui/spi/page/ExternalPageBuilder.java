package io.quarkus.devui.spi.page;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.jboss.logging.Logger;

import io.quarkus.runtime.AddressResolver;

public class ExternalPageBuilder extends PageBuilder<ExternalPageBuilder> {
    private static final Logger log = Logger.getLogger(ExternalPageBuilder.class);

    private static final String QWC_EXTERNAL_PAGE_JS = "qwc-external-page.js";
    private static final String EXTERNAL_URL = "externalUrl";
    private static final String DYNAMIC_URL = "dynamicUrlMethodName";
    private static final String MIME_TYPE = "mimeType";
    private static final String RESOLVE_URL_METHOD = "devui-address:resolve";

    public static final String MIME_TYPE_HTML = "text/html";
    public static final String MIME_TYPE_JSON = "application/json";
    public static final String MIME_TYPE_YAML = "application/yaml";
    public static final String MIME_TYPE_PDF = "application/pdf";

    protected ExternalPageBuilder(String title) {
        super();
        super.title = title;
        super.componentLink = QWC_EXTERNAL_PAGE_JS;
        super.internalComponent = true;// As external page runs on "internal" namespace
    }

    /**
     * Sets the URL of the page.
     * <p>
     * The URL can refer to a server of the application, such as {@code quarkus://vertx-management/q/health}. The Dev UI
     * resolves it at runtime, when the host and port of the server are known.
     *
     * @param url the URL of the page
     * @return this builder
     * @see AddressResolver
     */
    public ExternalPageBuilder url(String url) {
        return url(url, null);
    }

    /**
     * Sets the URL of the page, and the URL to open the page in a new tab.
     *
     * @param url the URL of the page. See {@link #url(String)}
     * @param externalLink the URL to open in a new tab. Not used if {@code url} is a {@code quarkus://} URL, because the
     *        Dev UI links to the resolved URL
     * @return this builder
     */
    public ExternalPageBuilder url(String url, String externalLink) {
        if (url == null || url.isEmpty()) {
            throw new RuntimeException("Invalid external URL, can not be empty");
        }
        if (url.startsWith(AddressResolver.SCHEME + "://")) {
            return dynamicUrlJsonRPCMethodName(RESOLVE_URL_METHOD, Map.of("url", url));
        }
        super.metadata.put(EXTERNAL_URL, url);
        if (externalLink != null) {
            return staticLabel("<a style='color: var(--lumo-contrast-80pct);' href='" + externalLink
                    + "' target='_blank'><vaadin-icon class='icon' icon='font-awesome-solid:up-right-from-square'></vaadin-icon></a>");
        }
        return this;
    }

    @SuppressWarnings("unchecked")
    public ExternalPageBuilder dynamicUrlJsonRPCMethodName(String methodName) {
        if (methodName == null || methodName.isEmpty()) {
            throw new RuntimeException("Invalid dynamic URL Method name, can not be empty");
        }
        super.metadata.put(DYNAMIC_URL, methodName);
        if (methodName != null) {
            return staticLabel(
                    "<div style='color: var(--lumo-contrast-80pct);'  target='_blank'><vaadin-icon class='icon' icon='font-awesome-solid:up-right-from-square'></vaadin-icon></div>");
        }
        return this;
    }

    @SuppressWarnings("unchecked")
    public ExternalPageBuilder dynamicUrlJsonRPCMethodName(String methodName, Map<String, String> parameters) {
        dynamicUrlJsonRPCMethodName(methodName);
        if (parameters != null && !parameters.isEmpty()) {
            super.metadata.put(DYNAMIC_URL + "Params", parameters.entrySet().stream()
                    .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                            + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                    .reduce((a, b) -> a + "&" + b)
                    .orElse(""));
        }
        if (methodName != null) {
            return staticLabel(
                    "<div style='color: var(--lumo-contrast-80pct);'  target='_blank'><vaadin-icon class='icon' icon='font-awesome-solid:up-right-from-square'></vaadin-icon></div>");
        }
        return this;
    }

    public ExternalPageBuilder isHtmlContent() {
        return mimeType(MIME_TYPE_HTML);
    }

    public ExternalPageBuilder isJsonContent() {
        return mimeType(MIME_TYPE_JSON);
    }

    public ExternalPageBuilder isYamlContent() {
        return mimeType(MIME_TYPE_YAML);
    }

    public ExternalPageBuilder isPdfContent() {
        return mimeType(MIME_TYPE_PDF);
    }

    public ExternalPageBuilder mimeType(String mimeType) {
        if (mimeType == null || mimeType.isEmpty()) {
            throw new RuntimeException("Invalid mimeType, can not be empty");
        }
        if (super.metadata.containsKey(MIME_TYPE)) {
            log.warn("MimeType already set to " + super.metadata.get(MIME_TYPE) + ", overriding with new value");
        }
        super.metadata.put(MIME_TYPE, mimeType);
        return this;
    }

    public ExternalPageBuilder doNotEmbed() {
        return doNotEmbed(false);
    }

    public ExternalPageBuilder doNotEmbed(boolean includeInMenu) {
        super.embed = false;
        super.includeInMenu = includeInMenu;
        return this;
    }

}
