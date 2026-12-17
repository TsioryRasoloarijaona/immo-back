package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.dto.tresorerie.DecaissementFicheDto;
import com.tsix.immocrm.services.achat.document.ReglementPdfRenderer;
import org.springframework.stereotype.Component;

import java.util.List;

/** États imprimables d'un décaissement, dans l'ordre OMRAN (FEATURE-imp2-impression-reglements.md R1). */
@Component
class RegistreImpressionsDecaissement {

    static final String DROIT_IMPRESSION = "Yes.Stl.Front.Debit.SettlementList.toolPrint";

    private final List<EtatImpression<DecaissementFicheDto>> etats;

    RegistreImpressionsDecaissement(ReglementPdfRenderer renderer) {
        etats = List.of(
                new EtatImpression<>(RegistreImpressionsAchat.FICHE, RegistreImpressionsAchat.LIBELLE_FICHE,
                        DROIT_IMPRESSION, renderer::fiche),
                new EtatImpression<>("piece-reglement", "PIECE DE REGLEMENT", DROIT_IMPRESSION,
                        renderer::pieceReglement),
                new EtatImpression<>("recu", "RECU", DROIT_IMPRESSION, renderer::recu),
                new EtatImpression<>("proposition", "PROPOSITION DE PAIEMENT", DROIT_IMPRESSION,
                        renderer::proposition),
                new EtatImpression<>("cras", "CERTIFICAT DE RETENUE A LA SOURCE", DROIT_IMPRESSION, renderer::cras));
    }

    List<EtatImpression<DecaissementFicheDto>> etats() {
        return etats;
    }
}
