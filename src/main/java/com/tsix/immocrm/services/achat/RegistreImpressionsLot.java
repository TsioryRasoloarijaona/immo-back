package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.services.achat.document.LotPdfRenderer;
import com.tsix.immocrm.services.projet.ImpressionLot;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** États imprimables d'un lot, dans l'ordre OMRAN (Sorting), et leur code AdmReportData (FEATURE-imp6-impression-lots.md). */
@Component
class RegistreImpressionsLot {

    private static final String FICHE = "fiche";
    private static final String COMPARATIF = "comparatif";
    private static final String ETAT_PAIEMENTS = "etat-paiements";
    private static final String BORDEREAU = "bordereau";
    private static final String BORDEREAU_VIERGE = "bordereau-vierge";
    private static final String ESTIMATIF = "bordereau-estimatif";
    private static final String ESTIMATIF_VIERGE = "bordereau-estimatif-vierge";
    private static final Map<String, String> CODES_OMRAN = Map.of(
            FICHE, "PrjMarketFiche",
            COMPARATIF, "PrjMarketWorkingOutComparaison",
            ETAT_PAIEMENTS, "PrjMarketBalanceSheet",
            BORDEREAU, "PrjMarketPriceSchedule",
            BORDEREAU_VIERGE, "PrjMarketPriceScheduleEmpty",
            ESTIMATIF, "PrjMarketPriceScheduleEstimation",
            ESTIMATIF_VIERGE, "PrjMarketPriceScheduleEmptyEstimation");

    private final List<EtatImpression<ImpressionLot>> etats;

    RegistreImpressionsLot(LotPdfRenderer renderer) {
        etats = List.of(
                new EtatImpression<>(FICHE, "FICHE LOT", RegistreImpressionsDecompte.DROIT_IMPRESSION, renderer::fiche),
                new EtatImpression<>(COMPARATIF, "Tableau comparatif des quantités et des dépenses exécutés et prévues",
                        RegistreImpressionsDecompte.DROIT_IMPRESSION, renderer::comparatif),
                new EtatImpression<>(ETAT_PAIEMENTS, "ETAT DES PAIEMENTS", RegistreImpressionsDecompte.DROIT_IMPRESSION,
                        renderer::etatPaiements),
                bordereau(BORDEREAU, "Bordereau des prix", l -> renderer.bordereau(l, false, true)),
                bordereau(BORDEREAU_VIERGE, "Bordereau des prix vierge", l -> renderer.bordereau(l, false, false)),
                bordereau(ESTIMATIF, "Bordereau estimatif", l -> renderer.bordereau(l, true, true)),
                bordereau(ESTIMATIF_VIERGE, "Bordereau estimatif vierge", l -> renderer.bordereau(l, true, false)));
    }

    private static EtatImpression<ImpressionLot> bordereau(String code, String libelle, Function<ImpressionLot, byte[]> rendu) {
        return new EtatImpression<>(code, libelle, RegistreImpressionsDecompte.DROIT_IMPRESSION, rendu);
    }

    /** États proposés pour le lot par le paramétrage OMRAN (entité / statut), avant tout droit. */
    List<EtatImpression<ImpressionLot>> proposes(ImpressionLot lot) {
        return etats.stream().filter(e -> lot.propose(CODES_OMRAN.get(e.code()))).toList();
    }
}
