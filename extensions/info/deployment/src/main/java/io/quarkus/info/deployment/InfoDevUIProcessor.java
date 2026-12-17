package io.quarkus.info.deployment;

import java.util.Optional;

import io.quarkus.deployment.IsDevelopment;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.devui.spi.page.CardPageBuildItem;
import io.quarkus.devui.spi.page.ExternalPageBuilder;
import io.quarkus.devui.spi.page.Page;
import io.quarkus.devui.spi.page.WebComponentPageBuilder;

/**
 * This processor is responsible for the dev ui widget.
 */
public class InfoDevUIProcessor {

    @BuildStep(onlyIf = IsDevelopment.class)
    void create(
            BuildProducer<CardPageBuildItem> cardPageProducer,
            Optional<InfoEndpointBuildItem> infoEndpoint) {

        // Both pages show data that is only available if the endpoint is enabled
        if (infoEndpoint.isEmpty()) {
            return;
        }

        WebComponentPageBuilder infoPage = Page.webComponentPageBuilder()
                .title("Information")
                .icon("font-awesome-solid:circle-info")
                .componentLink("qwc-info.js");

        ExternalPageBuilder rawPage = Page.externalPageBuilder("Raw")
                .url(infoEndpoint.get().getUrl())
                .icon("font-awesome-solid:circle-info")
                .isJsonContent();

        CardPageBuildItem cardBuildItem = new CardPageBuildItem();
        cardBuildItem.addPage(infoPage);
        cardBuildItem.addPage(rawPage);
        cardPageProducer.produce(cardBuildItem);
    }

}
