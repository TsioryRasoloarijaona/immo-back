package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.entities.prj.PrjMarket;
import com.tsix.immocrm.services.achat.EtatsProposesOmran;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Lecture unique des données d'impression d'un lot (404 si invisible, même règle que la fiche). */
@Component
public class LectureImpressionLot {

    private final LotsProjetService lots;
    private final EtatsProposesOmran etatsProposes;

    LectureImpressionLot(LotsProjetService lots, EtatsProposesOmran etatsProposes) {
        this.lots = lots;
        this.etatsProposes = etatsProposes;
    }

    public ImpressionLot lire(UUID id) {
        PrjMarket m = lots.visible(id);
        return new ImpressionLot(m.getCode(), m.getDescription(), etatsProposes.masques(
                m.getStrEntity() == null ? null : m.getStrEntity().getId(),
                m.getStrStatus() == null ? null : m.getStrStatus().getId()));
    }
}
