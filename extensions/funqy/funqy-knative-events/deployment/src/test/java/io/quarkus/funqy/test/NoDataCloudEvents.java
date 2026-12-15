package io.quarkus.funqy.test;

import io.quarkus.funqy.Funq;
import io.quarkus.funqy.knative.events.CloudEvent;
import io.quarkus.funqy.knative.events.CloudEventMapping;

public class NoDataCloudEvents {

    static final String NO_DATA = "no data";

    @Funq
    @CloudEventMapping(trigger = "no-data-bytes")
    public String bytes(CloudEvent<byte[]> event) {
        byte[] data = event.data();
        return data == null ? NO_DATA : data.length + " bytes";
    }

    @Funq
    @CloudEventMapping(trigger = "no-data-bean")
    public String bean(CloudEvent<ExposedCloudEvents.TestBean> event) {
        ExposedCloudEvents.TestBean data = event.data();
        return data == null ? NO_DATA : data.getS();
    }

    @Funq
    @CloudEventMapping(trigger = "no-data-unwrapped")
    public String unwrapped(String data) {
        return data == null ? NO_DATA : data;
    }
}
