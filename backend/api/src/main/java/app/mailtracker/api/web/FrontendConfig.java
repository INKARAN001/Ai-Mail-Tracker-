package app.mailtracker.api.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

import java.io.IOException;
import java.time.Duration;

/**
 * Serves the built React app from the API itself, for hosting with a single service (the free
 * Render setup). On by setting {@code WEB_STATIC_DIR} to the folder holding index.html. Off by
 * default: locally and on Cloud Run, nginx serves the app and passes /api/ on.
 *
 * <p>Any path that is not a file, an API call or a missing asset gets index.html, so the
 * app's own pages (and a page reload on them) work.
 */
@Configuration
@ConditionalOnExpression("'${mailtracker.web.static-dir:}' != ''")
public class FrontendConfig implements WebMvcConfigurer {

    private final String location;

    public FrontendConfig(@Value("${mailtracker.web.static-dir}") String staticDir) {
        String dir = staticDir.replace('\\', '/');
        this.location = "file:" + (dir.endsWith("/") ? dir : dir + "/");
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        // Spring never looks up a file for the bare "/", so send it to the app explicitly.
        registry.addViewController("/").setViewName("forward:/index.html");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // Vite puts a content hash in every file name under assets/, so they can be kept a year.
        registry.addResourceHandler("/assets/**")
                .addResourceLocations(location + "assets/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
        registry.addResourceHandler("/**")
                .addResourceLocations(location)
                .setCacheControl(CacheControl.noCache())
                .resourceChain(true)
                .addResolver(new AppPageResolver());
    }

    static final class AppPageResolver extends PathResourceResolver {
        @Override
        protected Resource getResource(String resourcePath, Resource location) throws IOException {
            // Spring's own lookup: it also refuses paths that would leave the folder.
            Resource file = super.getResource(resourcePath, location);
            if (file != null) {
                return file;
            }
            String lastPart = resourcePath.substring(resourcePath.lastIndexOf('/') + 1);
            if (resourcePath.startsWith("api/") || resourcePath.startsWith("actuator/") || lastPart.contains(".")) {
                return null; // an unknown API path or a missing file: a plain 404, not the app
            }
            return super.getResource("index.html", location);
        }
    }
}
