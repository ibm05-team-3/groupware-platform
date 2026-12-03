package com.goodlifecoder.groupware.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.security.KeyFactory;
import java.security.interfaces.ECPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * [클래스] JwtDecoderFactory — 팀 Gateway와 같은 EC PEM → JWK → Nimbus ES256 검증기를 구성한다. 호출: 운영/개발 Decoder
 * 설정 → (여기) → Resource Server. 공개 키만 읽으며 서명 키는 취급하지 않는다.
 */
final class JwtDecoderFactory {
  private JwtDecoderFactory() {}

  /**
   * 입력: X.509 공개 키 PEM, 발급자 / 출력: ES256 전용 Decoder. 서명·발급자·시간을 검증하고 만료 없는 토큰도 거절한다. 키가 잘못되면 기동에
   * 실패한다.
   */
  static NimbusJwtDecoder create(String pem, String issuer, String keyId) {
    try {
      // 1) RSA 전용 public-key-location 대신 EC 키를 직접 해석한다.
      String body =
          pem.replace("-----BEGIN PUBLIC KEY-----", "")
              .replace("-----END PUBLIC KEY-----", "")
              .replaceAll("\\s", "");
      var key =
          (ECPublicKey)
              KeyFactory.getInstance("EC")
                  .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(body)));
      if (!Curve.P_256.equals(Curve.forECParameterSpec(key.getParams()))) {
        throw new IllegalArgumentException("ES256에는 P-256 공개 키가 필요합니다.");
      }
      // 2) user-service가 발급 헤더에 넣는 kid도 일치시켜 실제 팀 토큰을 선택한다.
      var jwk =
          new ECKey.Builder(Curve.P_256, key).keyID(keyId).algorithm(JWSAlgorithm.ES256).build();
      var decoder =
          NimbusJwtDecoder.withJwkSource(new ImmutableJWKSet<>(new JWKSet(jwk)))
              .jwsAlgorithm(SignatureAlgorithm.ES256)
              .build();
      decoder.setJwtValidator(
          new DelegatingOAuth2TokenValidator<>(
              JwtValidators.createDefaultWithIssuer(issuer),
              jwt ->
                  keyId.equals(jwt.getHeaders().get("kid"))
                      ? OAuth2TokenValidatorResult.success()
                      : OAuth2TokenValidatorResult.failure(
                          new OAuth2Error("invalid_token", "키 식별자가 필요합니다.", null)),
              jwt ->
                  jwt.getExpiresAt() == null
                      ? OAuth2TokenValidatorResult.failure(
                          new OAuth2Error("invalid_token", "만료가 필요합니다.", null))
                      : OAuth2TokenValidatorResult.success()));
      return decoder;
    } catch (Exception ex) {
      throw new IllegalStateException("JWT EC 공개 키 설정을 확인하세요.", ex);
    }
  }
}
