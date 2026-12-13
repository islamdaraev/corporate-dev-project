package bloodbank.config;

import bloodbank.domain.AppUser;
import bloodbank.domain.AppUserRepository;
import bloodbank.domain.BloodGroup;
import bloodbank.domain.BloodRequest;
import bloodbank.domain.BloodRequestRepository;
import bloodbank.domain.MissingRequest;
import bloodbank.domain.MissingUser;
import bloodbank.domain.RequestConflict;
import bloodbank.domain.RequestStatus;
import bloodbank.domain.RhFactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Заявки на кровь: человек оставляет, сотрудники видят, решает главврач.
 * Одобренная заявка сама пакет не назначает: получателя врач назначает отдельно.
 */
@Service
public class BloodRequestService {

    private static final Logger log = LoggerFactory.getLogger(BloodRequestService.class);
    // чтобы один человек не завалил врачей заявками
    private static final int OPEN_LIMIT = 3;
    private static final int LIST_LIMIT = 100;

    private final BloodRequestRepository requests;
    private final AppUserRepository users;

    public BloodRequestService(BloodRequestRepository requests, AppUserRepository users) {
        this.requests = requests;
        this.users = users;
    }

    /** Кто оставил заявку, берётся из токена, а не из тела запроса. */
    @Transactional
    public BloodRequest create(String username, BloodGroup group, RhFactor rh, String hospital, String comment) {
        AppUser user = users.findByUsername(username).orElseThrow(() -> new MissingUser(username));
        if (requests.countNew(user.id()) >= OPEN_LIMIT) {
            throw new RequestConflict("too many open requests");
        }
        UUID id = UUID.randomUUID();
        String note = comment == null || comment.isBlank() ? null : comment.trim();
        requests.add(id, user.id(), group, rh, hospital.trim(), note);
        log.info("заявка {} от {}", id, username);
        return require(id);
    }

    public List<BloodRequest> mine(String username) {
        return requests.findByUsername(username);
    }

    @PreAuthorize("hasAnyRole('LAB_TECHNICIAN', 'CHIEF_PHYSICIAN')")
    public List<BloodRequest> all() {
        return requests.findAll(LIST_LIMIT);
    }

    @PreAuthorize("hasRole('CHIEF_PHYSICIAN')")
    @Transactional
    public BloodRequest decide(UUID id, RequestStatus status, String actor) {
        if (!requests.decide(id, status, actor)) {
            require(id); // нет такой: 404, а если есть, значит решение уже принято
            throw new RequestConflict("request is already decided");
        }
        log.info("заявка {}: {}, решил {}", id, status, actor);
        return require(id);
    }

    private BloodRequest require(UUID id) {
        return requests.find(id).orElseThrow(() -> new MissingRequest(id));
    }
}
