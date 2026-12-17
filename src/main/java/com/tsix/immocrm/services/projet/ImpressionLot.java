package com.tsix.immocrm.services.projet;

import java.util.Set;

/** Données d'impression d'un lot ; {@code etatsMasques} = codes AdmReportData liés à l'entité mais pas au statut. */
public record ImpressionLot(String code, String description, Set<String> etatsMasques) {

    public boolean propose(String codeEtat) {
        return !etatsMasques.contains(codeEtat);
    }
}
