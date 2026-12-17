package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.services.achat.demandes.ImpressionDia;
import com.tsix.immocrm.services.achat.document.DiaPdfRenderer;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** États imprimables d'une DIA, dans l'ordre OMRAN, et leur code AdmReportData (FEATURE-imp5b-impression-dia.md). */
@Component
class RegistreImpressionsDia {

    static final String DROIT_IMPRESSION = "Yes.Buy.Front.CallOfTender.BuySelectionList.toolPrint";

    private static final Map<String, String> CODES_OMRAN = Map.of(
            RegistreImpressionsAchat.FICHE, "BuySelectionFiche",
            "comparaison", "BuySelectionComparaison",
            "ouverture-plis", "BuySelectionOuvertureDesPlis",
            "choix-fournisseur", "BuySelectionSupplierChoice");

    private final List<EtatImpression<ImpressionDia>> etats;

    RegistreImpressionsDia(DiaPdfRenderer renderer) {
        etats = List.of(
                new EtatImpression<>(RegistreImpressionsAchat.FICHE, RegistreImpressionsAchat.LIBELLE_FICHE,
                        DROIT_IMPRESSION, renderer::fiche),
                new EtatImpression<>("comparaison", "COMPARAISON", DROIT_IMPRESSION, renderer::comparaison),
                new EtatImpression<>("ouverture-plis", "TABLEAU D'OUVERTURE DES PLIS", DROIT_IMPRESSION,
                        renderer::ouverturePlis),
                new EtatImpression<>("choix-fournisseur", "CHOIX DU FOURNISSEUR", DROIT_IMPRESSION,
                        renderer::choixFournisseur));
    }

    /** États proposés pour la DIA par le paramétrage OMRAN (entité / statut), avant tout droit. */
    List<EtatImpression<ImpressionDia>> proposes(ImpressionDia dia) {
        return etats.stream().filter(e -> dia.propose(CODES_OMRAN.get(e.code()))).toList();
    }
}
