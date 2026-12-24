package protect.card_locker;

public class AppCardConfig {
    public int cardId;
    public String intentUri;

    public AppCardConfig(int cardId, String intentUri) {
        this.cardId = cardId;
        this.intentUri = intentUri;
    }
}
