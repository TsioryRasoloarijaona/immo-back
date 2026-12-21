package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.dto.projet.BordereauDto;
import com.tsix.immocrm.dto.projet.BordereauEstimatifDto;
import com.tsix.immocrm.entities.prj.PrjMarket;
import com.tsix.immocrm.services.achat.EtatsProposesOmran;
import com.tsix.immocrm.utils.TierNomFormatter;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Lecture unique des données d'impression d'un lot (404 si invisible, même règle que la fiche). */
@Component
public class LectureImpressionLot {

    private final LotsProjetService lots;
    private final EtatsProposesOmran etatsProposes;
    private final DonneesImpressionLot donnees;

    LectureImpressionLot(LotsProjetService lots, EtatsProposesOmran etatsProposes, DonneesImpressionLot donnees) {
        this.lots = lots;
        this.etatsProposes = etatsProposes;
        this.donnees = donnees;
    }

    public ImpressionLot lire(UUID id) {
        PrjMarket m = lots.visible(id);
        var p = m.getPrjProject();
        return new ImpressionLot(m.getCode(), m.getDescription(), etatsProposes.masques(
                m.getStrEntity() == null ? null : m.getStrEntity().getId(),
                m.getStrStatus() == null ? null : m.getStrStatus().getId()),
                p == null || p.getCfgCompany() == null ? null : p.getCfgCompany().getDescription(),
                p == null ? null : p.getDescription(), TierNomFormatter.nom(m.getCfgSupplier()),
                () -> donnees.comparatif(id), () -> donnees.paiements(id, null),
                () -> new FicheLot(lots.lot(id), lots.suivi(id), donnees.historique(id)), estimatif -> bordereau(id, estimatif));
    }

    private BordereauImprime bordereau(UUID id, boolean estimatif) {
        if (estimatif) {
            BordereauEstimatifDto b = lots.bordereauEstimatif(id);
            return BordereauImprime.de(b.groupes(), b.lignes(), b.totaux());
        }
        BordereauDto b = lots.bordereau(id);
        return BordereauImprime.de(b.groupes(), b.lignes(), b.totaux());
    }
}
