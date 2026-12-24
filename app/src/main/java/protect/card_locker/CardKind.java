package protect.card_locker;

public enum CardKind {
    CODE(0),
    WEB(1),
    API(2),
    APP(3);

    private final int dbValue;

    CardKind(int dbValue) {
        this.dbValue = dbValue;
    }

    public int dbValue() {
        return dbValue;
    }

    public static CardKind fromDb(int value) {
        for (CardKind kind : values()) {
            if (kind.dbValue == value) {
                return kind;
            }
        }
        return CODE;
    }
}
