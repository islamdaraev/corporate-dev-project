package bloodbank.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Секреты: в файлах проекта их нет, чужим секретом пропуск не выписать. База не нужна. */
class SecretsTest {

    // секреты в тесте случайные: ни одной строки-секрета в git (в том числе старого)
    private static String randomSecret() {
        return UUID.randomUUID().toString() + UUID.randomUUID();
    }

    private static List<String> settings(String file) throws IOException {
        return Files.readAllLines(Path.of("src/main/resources", file), StandardCharsets.UTF_8).stream()
                .map(String::trim)
                .filter(line -> line.startsWith("secret:") || line.startsWith("password:"))
                .toList();
    }

    @Test
    void tokenSignedWithAnyOtherSecretIsRefused() {
        JwtConfig config = new JwtConfig();
        JwtDecoder ours = config.jwtDecoder(config.jwtKey(randomSecret()));
        SecretKey stranger = config.jwtKey(randomSecret());
        String forged = new TokenService(new NimbusJwtEncoder(new ImmutableSecret<>(stranger)))
                .issue(UsernamePasswordAuthenticationToken.authenticated(
                        "chief", null, List.of(new SimpleGrantedAuthority("ROLE_CHIEF_PHYSICIAN"))));

        assertThrows(Exception.class, () -> ours.decode(forged));
    }

    @Test
    void aShortSecretStopsTheApplication() {
        assertThrows(IllegalStateException.class, () -> new JwtConfig().jwtKey("secret"));
    }

    @Test
    void yamlFilesContainOnlyReferencesInsteadOfSecretsAndPasswords() throws IOException {
        for (String file : List.of("application.yml", "application-dev.yml", "application-prod.yml")) {
            for (String line : settings(file)) {
                String value = line.substring(line.indexOf(':') + 1).trim();
                assertTrue(value.startsWith("${CSS_"), file + ": значение должно быть ссылкой ${CSS_...}");
            }
        }
    }

    @Test
    void theRealSettingsFileIsIgnoredByGitAndTheExampleHasNoValues() throws IOException {
        assertTrue(Files.readAllLines(Path.of(".gitignore")).contains("secrets.properties"));
        Files.readAllLines(Path.of("secrets.example.properties"), StandardCharsets.UTF_8).stream()
                .filter(line -> line.startsWith("CSS_"))
                .forEach(line -> assertEquals(line.length(), line.indexOf('=') + 1,
                        "в примере не должно быть значений"));
    }

    @Test
    void aMissingSettingStopsTheStartAndIsNamed() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.datasource.password", "${CSS_NOT_SET_ANYWHERE}");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> RequiredSettings.checkSecretSettings(environment).postProcessBeanFactory(null));

        assertTrue(error.getMessage().contains("CSS_NOT_SET_ANYWHERE"));
    }
}
