package bloodbank.config;

import bloodbank.client.DownstreamClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** Включает привязку yaml к DownstreamProperties и собирает RestClient для больницы. */
@Configuration
@EnableConfigurationProperties(DownstreamProperties.class)
public class DownstreamConfig {

    @Bean
    RestClient hospitalRestClient(RestClient.Builder builder, DownstreamProperties props) {
        return DownstreamClient.restClient(builder, props);
    }
}
