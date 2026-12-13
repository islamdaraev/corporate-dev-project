package bloodbank.persistence;

import bloodbank.domain.AppUser;
import bloodbank.domain.AppUserRepository;
import bloodbank.domain.Role;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Пользователи в базе. Имя приходит параметром запроса, поэтому SQL-инъекция через него невозможна. */
@Repository
public class AppUserJpa implements AppUserRepository {

    private final EntityManager em;

    public AppUserJpa(EntityManager em) {
        this.em = em;
    }

    @Override
    public void add(AppUser user) {
        em.persist(new AppUserEntity(user.id(), user.username(), user.passwordHash(), user.role().name()));
        // flush сразу: если имя занято, UNIQUE в базе откажет здесь, внутри try в UserService
        em.flush();
    }

    @Override
    public Optional<AppUser> findByUsername(String username) {
        List<Object[]> rows = em.createQuery(
                        "select u.id, u.username, u.passwordHash, u.role from AppUserEntity u "
                                + "where u.username = :name", Object[].class)
                .setParameter("name", username)
                .getResultList();
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Object[] row = rows.get(0);
        return Optional.of(new AppUser((UUID) row[0], (String) row[1], (String) row[2],
                Role.valueOf((String) row[3])));
    }

    @Override
    public boolean existsWithRole(Role role) {
        Long n = em.createQuery("select count(u) from AppUserEntity u where u.role = :role", Long.class)
                .setParameter("role", role.name())
                .getSingleResult();
        return n > 0;
    }

    @Override
    public void changeRole(String username, Role role) {
        em.createQuery("update AppUserEntity u set u.role = :role where u.username = :name")
                .setParameter("role", role.name())
                .setParameter("name", username)
                .executeUpdate();
    }
}
