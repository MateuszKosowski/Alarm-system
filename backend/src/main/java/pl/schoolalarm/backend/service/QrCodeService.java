package pl.schoolalarm.backend.service;

import java.util.Map;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

@Service
public class QrCodeService {

    public String svg(String content) {
        return svg(content, "Kod QR dołączenia do szkoły");
    }

    public String svg(String content, String ariaLabel) {
        try {
            BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 1, 1,
                    Map.of(EncodeHintType.CHARACTER_SET, "UTF-8", EncodeHintType.MARGIN, 4,
                            EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
            StringBuilder svg = new StringBuilder("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ")
                    .append(matrix.getWidth()).append(' ').append(matrix.getHeight())
                    .append("\" width=\"240\" height=\"240\" role=\"img\" aria-label=\"")
                    .append(HtmlUtils.htmlEscape(ariaLabel)).append("\" shape-rendering=\"crispEdges\">")
                    .append("<rect width=\"100%\" height=\"100%\" fill=\"white\"/><path fill=\"black\" d=\"");
            for (int y = 0; y < matrix.getHeight(); y++) {
                for (int x = 0; x < matrix.getWidth(); x++) {
                    if (matrix.get(x, y)) svg.append('M').append(x).append(' ').append(y).append("h1v1h-1z");
                }
            }
            return svg.append("\"/></svg>").toString();
        } catch (WriterException exception) {
            throw new IllegalStateException("Cannot generate local QR code", exception);
        }
    }
}
