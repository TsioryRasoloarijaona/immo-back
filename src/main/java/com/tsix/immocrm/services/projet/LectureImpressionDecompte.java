package com.tsix.immocrm.services.projet;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Lecture d'un décompte pour ses impressions : mêmes refus que la fiche (404 hors périmètre). */
@Service
@Transactional(readOnly = true)
public class LectureImpressionDecompte {

    private final DecomptesProjetService decomptes;

    LectureImpressionDecompte(DecomptesProjetService decomptes) {
        this.decomptes = decomptes;
    }

    public void verifierVisible(UUID id) {
        decomptes.visible(id);
    }

    public ImpressionDecompte lire(UUID id) {
        return new ImpressionDecompte(decomptes.decompte(id));
    }
}
