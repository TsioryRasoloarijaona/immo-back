package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.services.projet.ImpressionDecompte.Paiement;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Rang;

import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Données d'impression d'un lot ; {@code etatsMasques} = codes AdmReportData liés à l'entité mais pas au statut.
 * Comparatif, paiements, fiche et bordereau (argument : estimatif) sont calculés à la demande.
 */
public record ImpressionLot(String code, String description, Set<String> etatsMasques, String societe,
                            String projet, String fournisseur, Supplier<List<Rang>> comparatif,
                            Supplier<List<Paiement>> paiements, Supplier<FicheLot> fiche,
                            Function<Boolean, BordereauImprime> bordereau) {

    public boolean propose(String codeEtat) {
        return !etatsMasques.contains(codeEtat);
    }
}
