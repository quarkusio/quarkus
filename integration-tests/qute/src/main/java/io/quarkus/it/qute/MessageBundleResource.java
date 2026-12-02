package io.quarkus.it.qute;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.quarkus.qute.TemplateInstance;
import io.quarkus.qute.i18n.Message;
import io.quarkus.qute.i18n.MessageBundle;

@Path("/messagebundle")
public class MessageBundleResource {

    @GET
    @Produces(MediaType.TEXT_PLAIN)
    public TemplateInstance get() {
        return new status(new ServiceHealth(false, 3));
    }

    record status(ServiceHealth status) implements TemplateInstance {
    };

    // ServiceHealth is used both in the template and as a message bundle method argument;
    // the generated value resolver must contain all members used in the template
    public record ServiceHealth(boolean ok, long failures) {

        public boolean degraded() {
            return !ok;
        }
    }

    // The name of a nested message bundle is defaulted to "MessageBundleResource_AppMessages"
    @MessageBundle(MessageBundle.DEFAULT_NAME)
    public interface AppMessages {

        @Message("{count} failures")
        String failures(long count);
    }

}
