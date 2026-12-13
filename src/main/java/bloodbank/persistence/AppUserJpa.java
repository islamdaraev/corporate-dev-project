package bloodbank.persistence;

import bloodbank.domain.AppUser;
import bloodbank.domain.AppUserRepository;
import bloodbank.domain.Profile;
import bloodbank.domain.Role;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Пользователи в базе. Всё от клиента приходит параметрами запроса, поэтому SQL-инъекция невозможна. */
@Repository
public class AppUserJpa implements AppUserRepository {

    private final EntityManager em;

    public AppUserJpa(EntityManager em) {
        this.em = em;
    }

    @Override
    public void add(AppUser user, Profile profile) {
        em.persist(new AppUserEntity(user.id(), user.username(), user.passwordHash(), user.role().name(),
                profile.fullName(), profile.iin(), profile.phone(), profile.email()));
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
    public Optional<Profile> findProfile(String username) {
        return em.createQuery("select u.fullName, u.iin, u.phone, u.email from AppUserEntity u "
                        + "where u.username = :name", Object[].class)
                .setParameter("name", username)
                .getResultList().stream()
                .map(row -> new Profile((String) row[0], (String) row[1], (String) row[2], (String) row[3]))
                .findFirst();
    }

    @Override
    public Optional<String> findUsernameByIin(String iin) {
        return em.createQuery("select u.username from AppUserEntity u where u.iin = :iin", String.class)
                .setParameter("iin", iin)
                .getResultList().stream().findFirst();
    }

    @Override
    public Optional<String> findUsernameByEmail(String email) {
        return em.createQuery("select u.username from AppUserEntity u where u.email = :email", String.class)
                .setParameter("email", email)
                .getResultList().stream().findFirst();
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
