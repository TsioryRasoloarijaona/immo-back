package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.services.achat.document.DecomptePdfRenderer;
import com.tsix.immocrm.services.projet.ImpressionDecompte;
import org.springframework.stereotype.Component;

import java.util.List;

/** États imprimables d'un décompte, dans l'ordre OMRAN (FEATURE-imp3-impression-decomptes.md R1). */
@Component
class RegistreImpressionsDecompte {

    static final String DROIT_IMPRESSION = "Yes.Prj.Front.Market.MarketMonitoringList.toolPrint";

    private final List<EtatImpression<ImpressionDecompte>> etats;

    RegistreImpressionsDecompte(DecomptePdfRenderer renderer) {
        etats = List.of(
                new EtatImpression<>("comparatif", "Tableau comparatif des quantités et des dépenses exécutés et prévues",
                        DROIT_IMPRESSION, renderer::comparatif),
                new EtatImpression<>("cumul-groupes", "CUMUL HT PAR GROUPE", DROIT_IMPRESSION, renderer::cumulGroupes),
                new EtatImpression<>(RegistreImpressionsAchat.FICHE, RegistreImpressionsAchat.LIBELLE_FICHE,
                        DROIT_IMPRESSION, renderer::fiche));
    }

    List<EtatImpression<ImpressionDecompte>> etats() {
        return etats;
    }
}
