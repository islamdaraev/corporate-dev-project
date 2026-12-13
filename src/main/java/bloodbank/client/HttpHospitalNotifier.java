package bloodbank.client;

import bloodbank.domain.DownstreamRejected;
import bloodbank.domain.DownstreamUnavailable;
import bloodbank.domain.HospitalNotifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;

/**
 * Настоящий вызов больницы: POST /notifications с телом {"businessKey": "..."}.
 * Что снаружи видно из этого класса: либо тишина (больница ответила 2xx), либо одно из двух
 * своих исключений. Исключения RestClient и коды чужого сервиса дальше не уходят.
 *   - DownstreamUnavailable: таймаут, отказ соединения, 429, 5xx (позже может получиться);
 *   - DownstreamRejected: остальные 4xx и всё, что не 2xx (повтор не поможет).
 * Повторов нет: POST уходит один раз.
 */
@Component
public class HttpHospitalNotifier implements HospitalNotifier {

    private final RestClient hospital;

    public HttpHospitalNotifier(RestClient hospital) {
        this.hospital = hospital;
    }

    @Override
    public void notifyIssued(String businessKey) {
        try {
            // заголовок X-Correlation-Id добавляет сам клиент (см. DownstreamClient)
            ResponseEntity<Void> response = hospital.post()
                    .uri("/notifications")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("businessKey", businessKey))
                    .retrieve()
                    .toBodilessEntity();
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new DownstreamRejected("больница ответила неожиданным кодом " + response.getStatusCode().value());
            }
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            if (status == 429 || status >= 500) {
                throw new DownstreamUnavailable("больница ответила " + status, ex);
            }
            throw new DownstreamRejected("больница отклонила запрос: " + status);
        } catch (ResourceAccessException ex) {
            // сюда попадают таймаут и отказ соединения (сервер не слушает порт)
            throw new DownstreamUnavailable("больница не ответила: " + ex.getMostSpecificCause().getClass().getSimpleName(), ex);
        }
    }
}
