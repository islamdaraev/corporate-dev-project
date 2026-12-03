package bloodbank.handler;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Первый фильтр в цепочке (раньше Spring Security), поэтому номер есть даже у ответов 401 и 403.
 * Берёт X-Correlation-Id из запроса или заводит новый, кладёт в MDC и в заголовок ответа.
 * MDC привязан к потоку, поэтому в finally его обязательно чистим: поток вернётся в пул.
 *
 * Фильтр работает и на переадресации ошибки (/error). Так бывает, когда запрос отклонён ещё до контроллера
 * (например, адрес с двойным слэшем): Tomcat отправляет ответ на /error, и без фильтра там не было бы номера.
 * Выбранный номер хранится в атрибуте запроса, поэтому на обоих проходах он один и тот же.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationFilter extends OncePerRequestFilter {

    /** Где в запросе лежит выбранный номер: чтобы на /error был тот же, что и в первом проходе. */
    static final String ATTRIBUTE = CorrelationFilter.class.getName() + ".id";

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String id = (String) request.getAttribute(ATTRIBUTE);
        if (id == null) {
            id = CorrelationId.fromRequest(request);
            request.setAttribute(ATTRIBUTE, id);
        }
        MDC.put(CorrelationId.KEY, id);
        response.setHeader(CorrelationId.HEADER, id);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(CorrelationId.KEY);
        }
    }
}
