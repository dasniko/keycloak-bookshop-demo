package dasniko.keycloak.shop.cart;

import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.DefaultClientTlsStrategy;
import org.apache.hc.client5.http.ssl.HostnameVerificationPolicy;
import org.apache.hc.core5.ssl.SSLContextBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import javax.net.ssl.SSLContext;
import java.util.List;
import java.util.Set;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

	@Bean
	public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
		http
			.cors(corsConfig -> corsConfigurationSource())
			// Spring Security exempts only Bearer requests from CSRF, not DPoP requests (7.1.0); both are token-authenticated
			.csrf(csrf -> csrf.ignoringRequestMatchers(
				request -> StringUtils.startsWithIgnoreCase(request.getHeader(HttpHeaders.AUTHORIZATION), "DPoP ")))
			.authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
			.oauth2ResourceServer(oauth2 -> oauth2
				.jwt(jwtConfigurer -> jwtConfigurer.jwtAuthenticationConverter(jwt -> new JwtAuthenticationToken(jwt, Set.of())))
				// checks the proof for "Authorization: DPoP ..." requests; "Bearer" requests keep the jwt() path,
				// where Spring Security rejects DPoP-bound tokens (cnf.jkt) on its own
				.dPoP(Customizer.withDefaults())
			);
		return http.build();
	}

	@Bean
	CorsConfigurationSource corsConfigurationSource() {
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOrigins(List.of("*"));
		configuration.setAllowedMethods(List.of("*"));
		configuration.setAllowedHeaders(List.of("*"));
		configuration.setExposedHeaders(List.of("DPoP-Nonce", "WWW-Authenticate"));
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", configuration);
		return source;
	}

	@Bean
	public JwtDecoder jwtDecoder(
		@Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri,
		@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuerUri,
		@Value("${spring.security.oauth2.resourceserver.jwt.audience}") String audience) throws Exception {

		SSLContext sslContext = SSLContextBuilder.create()
			.loadTrustMaterial((chain, authType) -> true)
			.build();

		DefaultClientTlsStrategy tlsStrategy = new DefaultClientTlsStrategy(
			sslContext,
			HostnameVerificationPolicy.CLIENT,
			(hostname, session) -> true
		);

		CloseableHttpClient httpClient = HttpClients.custom()
			.setConnectionManager(
				PoolingHttpClientConnectionManagerBuilder.create()
					.setTlsSocketStrategy(tlsStrategy)
					.build()
			).build();

		RestTemplate restTemplate = new RestTemplate(new HttpComponentsClientHttpRequestFactory(httpClient));

		NimbusJwtDecoder jwtDecoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri)
			.restOperations(restTemplate) // <-- der entscheidende Zusatz
			.jwsAlgorithms(algorithms -> {
				algorithms.add(SignatureAlgorithm.RS256);
				algorithms.add(SignatureAlgorithm.RS384);
				algorithms.add(SignatureAlgorithm.RS512);
				algorithms.add(SignatureAlgorithm.PS256);
				algorithms.add(SignatureAlgorithm.PS384);
				algorithms.add(SignatureAlgorithm.PS512);
				algorithms.add(SignatureAlgorithm.ES256);
				algorithms.add(SignatureAlgorithm.ES384);
				algorithms.add(SignatureAlgorithm.ES512);
			})
			.build();

		OAuth2TokenValidator<Jwt> audienceValidator = new AudienceValidator(audience);
		OAuth2TokenValidator<Jwt> withIssuer = JwtValidators.createDefaultWithIssuer(issuerUri);
		OAuth2TokenValidator<Jwt> withAudience = new DelegatingOAuth2TokenValidator<>(withIssuer, audienceValidator);

		jwtDecoder.setJwtValidator(withAudience);
		return jwtDecoder;
	}

}
