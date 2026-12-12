package dasniko.keycloak.shop;

import io.smallrye.jwt.util.KeyUtils;
import jakarta.annotation.security.PermitAll;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jose4j.jwk.JsonWebKey;
import org.jose4j.jwk.JsonWebKeySet;
import org.jose4j.jwk.PublicJsonWebKey;
import org.jose4j.jws.AlgorithmIdentifiers;

import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.RSAPublicKeySpec;

/**
 * Publishes the public key of the private_key_jwt client authentication, so that Keycloak can verify the client assertions.
 * The public key is derived from the configured private key, so there's only one key file to maintain.
 */
@Path("/.well-known/jwks.json")
@PermitAll
public class JwksResource {

	private final String jwks;

	public JwksResource(
		@ConfigProperty(name = "quarkus.oidc.credentials.jwt.key-file") String keyFile,
		@ConfigProperty(name = "quarkus.oidc.credentials.jwt.token-key-id") String keyId) throws Exception {
		RSAPrivateCrtKey privateKey = (RSAPrivateCrtKey) KeyUtils.readPrivateKey(keyFile);
		RSAPublicKeySpec publicKeySpec = new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent());
		PublicJsonWebKey jwk = PublicJsonWebKey.Factory.newPublicJwk(KeyFactory.getInstance("RSA").generatePublic(publicKeySpec));
		jwk.setKeyId(keyId);
		jwk.setUse("sig");
		jwk.setAlgorithm(AlgorithmIdentifiers.RSA_USING_SHA256);
		jwks = new JsonWebKeySet(jwk).toJson(JsonWebKey.OutputControlLevel.PUBLIC_ONLY);
	}

	@GET
	@Produces(MediaType.APPLICATION_JSON)
	public String jwks() {
		return jwks;
	}

}
