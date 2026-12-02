package com.tradewise.audit;

public record AuditChainVerification(boolean valid, long rowsChecked, Long firstBrokenId, String problem) {

    static AuditChainVerification ok(long rowsChecked) {
        return new AuditChainVerification(true, rowsChecked, null, null);
    }

    static AuditChainVerification broken(long rowsChecked, long id, String problem) {
        return new AuditChainVerification(false, rowsChecked, id, problem);
    }
}
