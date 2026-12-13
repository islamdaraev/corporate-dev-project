package bloodbank.client;

import bloodbank.config.DownstreamProperties;
import bloodbank.handler.CorrelationId;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import org.slf4j.MDC;

import java.net.http.HttpClient;

/**
 * Собирает RestClient для чужого сервиса (больницы). Адрес и таймаут берутся из настроек.
 * Один и тот же таймаут стоит и на соединение, и на ожидание ответа: ответ больницы
 * не должен держать наш поток дольше, чем сказано в настройках.
 * JDK HttpClient сам не повторяет POST: запрос уходит один раз.
 * Этот метод не требует Spring-контекста: тест таймаута вызывает его с RestClient.builder().
 */
public final class DownstreamClient {

    private DownstreamClient() {
    }

    public static RestClient restClient(RestClient.Builder builder, DownstreamProperties props) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(props.timeout())
                // обычный HTTP/1.1: без попытки "обновиться" до HTTP/2 на простом сервере
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(props.timeout());
        return builder
                .baseUrl(props.baseUrl())
                .requestFactory(factory)
                // номер запроса из MDC уходит больнице тем же заголовком: так логи двух сервисов связываются
                .requestInterceptor((request, body, execution) -> {
                    String id = MDC.get(CorrelationId.KEY);
                    if (id != null) {
                        request.getHeaders().set(CorrelationId.HEADER, id);
                    }
                    return execution.execute(request, body);
                })
                .build();
    }
}
