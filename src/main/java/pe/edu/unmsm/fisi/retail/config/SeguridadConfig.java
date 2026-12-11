package pe.edu.unmsm.fisi.retail.config;

import pe.edu.unmsm.fisi.retail.config.observabilidad.MetricasRetail;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.client.RestTemplate;
import pe.edu.unmsm.fisi.retail.integracion.seguridad.ClaveApimG7;

import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Seguridad de la API: validacion local del JWT que emite Seguridad (G7).
 *
 * <p>Retail <strong>no emite tokens ni valida contrasenias</strong>: eso es exclusivo de Seguridad.
 * Aqui solo se comprueba que el token sea legitimo y se usa su {@code sub} para resolver el perfil
 * operativo en {@code RET_PERSONAL_TIENDA} (seccion 2.4 del contrato v0.4).</p>
 *
 * <p>Durante la Semana 8, el token lo simula el frontend con los vendedores semilla, firmado con la
 * clave compartida de desarrollo. Cambiar al Seguridad real es reemplazar el decodificador por uno
 * que lea el JWKS publicado, sin tocar controladores ni servicios.</p>
 */
@Configuration
@EnableWebSecurity
public class SeguridadConfig {

    /**
     * Rutas publicas: el heartbeat de contingencia, la consola de la base en desarrollo y la
     * documentacion OpenAPI/Swagger, que describe el contrato sin exponer datos de negocio.
     */
    private static final String[] RUTAS_PUBLICAS = {
            "/api/v1/retail/health", "/actuator/health", "/h2-console/**",
            "/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**"};

    private final String claveMock;
    private final boolean tokensDePruebaHabilitados;
    private final String jwksUri;
    private final String emisor;
    private final String audiencia;
    /** Clave de suscripción del APIM de G7 para pedir el JWKS (contrato §4.1). Vacía: no se envía. */
    private final String claveApimG7;
    private final ObjectMapper mapper;

    /**
     * @param emisor    valor exacto que debe traer {@code iss} (SEG-1 de {@code seguridad.md}). Vacio: no se valida.
     * @param audiencia valor que debe contener {@code aud} (SEG-2). Vacio: no se valida.
     */
    @org.springframework.beans.factory.annotation.Autowired
    public SeguridadConfig(
            @Value("${retail.seguridad.mock.clave}") String claveMock,
            @Value("${retail.seguridad.mock.habilitado:false}") boolean tokensDePruebaHabilitados,
            @Value("${retail.seguridad.jwks-uri:https://g7-auth-service.onrender.com/api/v1/auth/.well-known/jwks.json}") String jwksUri,
            @Value("${retail.seguridad.issuer:}") String emisor,
            @Value("${retail.seguridad.audience:}") String audiencia,
            @Value("${retail.integracion.g7.apim-key:}") String claveApimG7,
            ObjectMapper mapper) {
        this.claveMock = claveMock;
        this.tokensDePruebaHabilitados = tokensDePruebaHabilitados;
        this.jwksUri = jwksUri;
        this.emisor = emisor == null ? "" : emisor.trim();
        this.audiencia = audiencia == null ? "" : audiencia.trim();
        this.claveApimG7 = claveApimG7 == null ? "" : claveApimG7;
        this.mapper = mapper;
    }

    /** Sin clave del APIM de G7 (pruebas de emisor y audiencia). */
    public SeguridadConfig(String claveMock, boolean tokensDePruebaHabilitados, String jwksUri,
                           String emisor, String audiencia, ObjectMapper mapper) {
        this(claveMock, tokensDePruebaHabilitados, jwksUri, emisor, audiencia, "", mapper);
    }

    /** Sin validacion de emisor ni audiencia (compatibilidad de las pruebas existentes). */
    public SeguridadConfig(String claveMock, boolean tokensDePruebaHabilitados, String jwksUri, ObjectMapper mapper) {
        this(claveMock, tokensDePruebaHabilitados, jwksUri, "", "", mapper);
    }

    @Bean
    @SuppressWarnings("java:S4502") // API REST stateless con JWT: CSRF no aplica (sin cookies de sesion)
    public SecurityFilterChain cadenaDeFiltros(HttpSecurity http) throws Exception {
        return http
                // La API no usa cookies de sesion, asi que CSRF no aplica: el token viaja en la cabecera.
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h.frameOptions(f -> f.sameOrigin()))  // consola H2 en desarrollo
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(RUTAS_PUBLICAS).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(puntoDeEntrada())
                        .accessDeniedHandler(manejadorDeAccesoDenegado()))
                .build();
    }

    private volatile JwtDecoder rs256Decoder;

    /**
     * Decodificador del token.
     *
     * <p>Valida los tokens reales RS256 de Seguridad (G7) contra su JWKS oficial (seccion 2.4 del
     * contrato). Los tokens HMAC firmados con la clave de desarrollo solo se aceptan con
     * {@code retail.seguridad.mock.habilitado=true} (perfil {@code local}: pruebas, CI, DAST y
     * performance en loopback). Esa clave esta en el repositorio, asi que en la nube se rechazan.</p>
     */
    @Bean
    public JwtDecoder decodificadorDeToken() {
        SecretKeySpec clave = new SecretKeySpec(claveMock.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        JwtDecoder hs256Decoder = NimbusJwtDecoder.withSecretKey(clave).build();

        return token -> {
            if ("RS256".equals(algoritmo(token))) {
                return resolverDecodificadorRs256().decode(token);
            }
            if (!tokensDePruebaHabilitados) {
                throw new BadJwtException("Solo se aceptan tokens RS256 emitidos por Seguridad (G7)");
            }
            return hs256Decoder.decode(token);
        };
    }

    private JwtDecoder resolverDecodificadorRs256() {
        if (rs256Decoder == null) {
            synchronized (this) {
                if (rs256Decoder == null) {
                    RestTemplate clienteJwks = new RestTemplate();
                    clienteJwks.getInterceptors().add(new ClaveApimG7(claveApimG7));
                    NimbusJwtDecoder decodificador = NimbusJwtDecoder.withJwkSetUri(jwksUri)
                            .jwsAlgorithm(SignatureAlgorithm.RS256).restOperations(clienteJwks).build();
                    decodificador.setJwtValidator(validadores());
                    rs256Decoder = decodificador;
                }
            }
        }
        return rs256Decoder;
    }

    /**
     * Vigencia del token siempre; emisor y audiencia si estan configurados (OWASP A07).
     * Sin estas reglas se aceptaria cualquier token firmado por G7, aunque fuera para otro sistema.
     */
    private OAuth2TokenValidator<Jwt> validadores() {
        List<OAuth2TokenValidator<Jwt>> reglas = new ArrayList<>();
        reglas.add(emisor.isEmpty() ? JwtValidators.createDefault() : JwtValidators.createDefaultWithIssuer(emisor));
        if (!audiencia.isEmpty()) {
            reglas.add(new JwtClaimValidator<Collection<String>>(JwtClaimNames.AUD,
                    aud -> aud != null && aud.contains(audiencia)));
        }
        return new DelegatingOAuth2TokenValidator<>(reglas);
    }

    /**
     * Algoritmo declarado en la cabecera del token. Una cabecera ilegible no se trata como HS256:
     * se rechaza (SEG-3), en lugar de tragar el error y probar con otro decodificador.
     */
    private String algoritmo(String token) {
        try {
            String cabecera = new String(Base64.getUrlDecoder().decode(token.split("\\.")[0]), StandardCharsets.UTF_8);
            return mapper.readTree(cabecera).path("alg").asText("");
        } catch (Exception e) {
            throw new BadJwtException("La cabecera del token no es legible", e);
        }
    }

    /** Token ausente, vencido o con firma invalida: {@code 401} en el formato canonico. */
    @Bean
    public AuthenticationEntryPoint puntoDeEntrada() {
        return (peticion, respuesta, excepcion) -> {
            MetricasRetail.rechazoSeguridad("token_invalido");
            escribirProblema(peticion, respuesta,
                HttpStatus.UNAUTHORIZED, "TOKEN_INVALIDO",
                "No autenticado", "El token esta ausente, vencido o su firma no es valida");
        };
    }

    /** Token valido pero sin permiso suficiente: {@code 403} en el formato canonico. */
    @Bean
    public AccessDeniedHandler manejadorDeAccesoDenegado() {
        return (peticion, respuesta, excepcion) -> {
            MetricasRetail.rechazoSeguridad("acceso_denegado");
            escribirProblema(peticion, respuesta,
                HttpStatus.FORBIDDEN, "ACCESO_DENEGADO",
                "Acceso denegado", "El token es valido pero no tiene permiso para esta operacion");
        };
    }

    /**
     * Escribe el error con la misma estructura que usa el resto de la API.
     *
     * <p>Estos dos casos los responde el filtro de seguridad antes de llegar a un controlador, de
     * modo que no pasan por el {@code GlobalExceptionHandler}: si no se escribieran aqui, el cliente
     * recibiria un formato distinto justo en los errores mas comunes.</p>
     */
    private void escribirProblema(HttpServletRequest peticion, HttpServletResponse respuesta,
                                  HttpStatus estado, String codigo, String titulo, String detalle)
            throws IOException {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(estado, detalle);
        problema.setType(URI.create("https://retail.g4/problemas/" + codigo.toLowerCase().replace('_', '-')));
        problema.setTitle(titulo);
        problema.setInstance(URI.create(peticion.getRequestURI()));
        problema.setProperty("code", codigo);
        problema.setProperty("correlationId", correlacion(peticion));
        problema.setProperty("timestamp", OffsetDateTime.now().toString());

        respuesta.setStatus(estado.value());
        respuesta.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        respuesta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        mapper.writeValue(respuesta.getOutputStream(), problema);
    }

    private String correlacion(HttpServletRequest peticion) {
        return pe.edu.unmsm.fisi.retail.config.gestionapi.Correlacion.de(peticion);
    }
}
