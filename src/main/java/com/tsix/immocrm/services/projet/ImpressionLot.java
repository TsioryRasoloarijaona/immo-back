package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.services.projet.ImpressionDecompte.Paiement;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Rang;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Données d'impression d'un lot ; {@code etatsMasques} = codes AdmReportData liés à l'entité mais pas au statut.
 * Comparatif et paiements sont calculés à la demande (la liste des impressions ne les lit pas).
 */
public record ImpressionLot(String code, String description, Set<String> etatsMasques, String societe,
                            String projet, String fournisseur, Supplier<List<Rang>> comparatif,
                            Supplier<List<Paiement>> paiements) {

    public boolean propose(String codeEtat) {
        return !etatsMasques.contains(codeEtat);
    }
}
