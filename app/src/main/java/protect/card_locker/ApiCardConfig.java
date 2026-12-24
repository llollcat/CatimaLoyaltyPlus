package protect.card_locker;

public class ApiCardConfig {
    public int cardId;
    public String requestBlob;
    public String extractMode;
    public String extractExpr;
    public String barcodeType;

    public ApiCardConfig(int cardId, String requestBlob, String extractMode, String extractExpr, String barcodeType) {
        this.cardId = cardId;
        this.requestBlob = requestBlob;
        this.extractMode = extractMode;
        this.extractExpr = extractExpr;
        this.barcodeType = barcodeType;
    }
}
