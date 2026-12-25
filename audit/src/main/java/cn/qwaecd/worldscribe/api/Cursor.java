package cn.qwaecd.worldscribe.api;

/** Opaque continuation. The engine binds each cursor to a live session and authorized query. */
public final class Cursor {
    private final long watermarkSeq;
    private final long occurredMillis;
    private final long seq;
    private final Object token;
    private final Query query;

    public Cursor(long watermarkSeq, long occurredMillis, long seq) {
        this(watermarkSeq, occurredMillis, seq, null, null);
    }

    private Cursor(long watermarkSeq, long occurredMillis, long seq, Object token, Query query) {
        this.watermarkSeq = watermarkSeq;
        this.occurredMillis = occurredMillis;
        this.seq = seq;
        this.token = token;
        this.query = query;
    }

    public long watermarkSeq() { return watermarkSeq; }
    public long occurredMillis() { return occurredMillis; }
    public long seq() { return seq; }

    public Cursor bind(Object token, Query query) {
        return new Cursor(watermarkSeq, occurredMillis, seq, token, query.after(null));
    }

    public boolean validFor(Object token, Query query) {
        return this.token != null && this.token == token && this.query.equals(query.after(null));
    }
}
