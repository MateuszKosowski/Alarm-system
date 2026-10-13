package pl.schoolalarm.backend.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;

import pl.schoolalarm.backend.config.AdminMfaProperties;

@Component
public class MfaQrCode {
    private final QrCodeService qr;
    private final AdminMfaProperties properties;

    public MfaQrCode(QrCodeService qr, AdminMfaProperties properties) {
        this.qr = qr;
        this.properties = properties;
    }

    public String svg(String username, String secret) {
        String issuer = properties.getIssuer();
        String uri = "otpauth://totp/" + encode(issuer + ":" + username)
                + "?secret=" + secret + "&issuer=" + encode(issuer)
                + "&algorithm=" + TotpService.ALGORITHM + "&digits=" + TotpService.DIGITS
                + "&period=" + TotpService.PERIOD_SECONDS;
        return qr.svg(uri, "Kod QR do aplikacji Authenticator");
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
