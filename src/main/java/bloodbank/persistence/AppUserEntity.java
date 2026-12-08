package bloodbank.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Одна строка таблицы app_user (V4, V7). Наружу эта сущность не выходит: хэш пароля не должен попасть в ответ. */
@Entity
@Table(name = "app_user")
public class AppUserEntity {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(nullable = false)
    private String role;

    @Column(name = "full_name")
    private String fullName;

    @Column(unique = true)
    private String iin;

    private String phone;

    @Column(unique = true)
    private String email;

    // время ставит база (DEFAULT now())
    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected AppUserEntity() {
    }

    public AppUserEntity(UUID id, String username, String passwordHash, String role,
                         String fullName, String iin, String phone, String email) {
        this.id = id;
        this.username = username;
        this.passwordHash = passwordHash;
        this.role = role;
        this.fullName = fullName;
        this.iin = iin;
        this.phone = phone;
        this.email = email;
    }
}
