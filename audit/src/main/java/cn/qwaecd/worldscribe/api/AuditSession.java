package cn.qwaecd.worldscribe.api;

/** A bounded view of one server instance. Closing the server invalidates all derived handles. */
public interface AuditSession {
    String scope();
    AuditWriter bind(TypeDef type);
    AuditReader readerFor(Access operator);
}
