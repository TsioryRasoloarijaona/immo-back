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
            "bordereau-prix", "BuySelectionPriceSchedule",
            "bordereau-prix-vierge", "BuySelectionPriceScheduleEmpty",
            "lettres-consultation", "BuySelectionConsultLetterList",
            "comparaison", "BuySelectionComparaison",
            "comparaison-differences", "BuySelectionComparaisonDifferences",
            "comparaison-ponderee", "BuySelectionComparaisonPondere",
            "ouverture-plis", "BuySelectionOuvertureDesPlis",
            "choix-fournisseur", "BuySelectionSupplierChoice");

    private final List<EtatImpression<ImpressionDia>> etats;

    RegistreImpressionsDia(DiaPdfRenderer renderer) {
        etats = List.of(
                new EtatImpression<>(RegistreImpressionsAchat.FICHE, RegistreImpressionsAchat.LIBELLE_FICHE,
                        DROIT_IMPRESSION, renderer::fiche),
                new EtatImpression<>("bordereau-prix", "BORDEREAU DES PRIX", DROIT_IMPRESSION,
                        renderer::bordereauPrix),
                new EtatImpression<>("bordereau-prix-vierge", "BORDEREAU DES PRIX VIERGE", DROIT_IMPRESSION,
                        renderer::bordereauPrixVierge),
                new EtatImpression<>("lettres-consultation", "LETTRES DE CONSULTATION", DROIT_IMPRESSION,
                        renderer::lettresConsultation),
                new EtatImpression<>("comparaison", "COMPARAISON", DROIT_IMPRESSION, renderer::comparaison),
                new EtatImpression<>("comparaison-differences", "COMPARAISON DES DIFFERENCES", DROIT_IMPRESSION,
                        renderer::comparaisonDifferences),
                new EtatImpression<>("comparaison-ponderee", "COMPARAISON PONDERE", DROIT_IMPRESSION,
                        renderer::comparaisonPonderee),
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
