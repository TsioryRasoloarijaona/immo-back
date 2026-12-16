package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.services.achat.PaiementApprouveService.Impression;
import com.tsix.immocrm.services.droits.DroitsOmran;
import com.tsix.immocrm.services.projet.ImpressionDecompte;
import com.tsix.immocrm.services.projet.LectureImpressionDecompte;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Impressions d'un décompte (FEATURE-imp3-impression-decomptes.md R1-R2). */
@Service
@Transactional(readOnly = true)
public class ImpressionsDecompteService {

    private final LectureImpressionDecompte lecture;
    private final DroitsOmran droits;
    private final RegistreImpressionsDecompte registre;

    ImpressionsDecompteService(LectureImpressionDecompte lecture, DroitsOmran droits, RegistreImpressionsDecompte registre) {
        this.lecture = lecture;
        this.droits = droits;
        this.registre = registre;
    }

    /** 404 si invisible ; sinon les états dont le compte porte le droit (jamais 403). */
    public List<ImpressionDisponibleDto> lister(UUID id) {
        lecture.verifierVisible(id);
        return EtatImpression.permis(registre.etats(), droits);
    }

    /** Ordre des refus : 404 fiche → 404 code non proposé → 403 droit d'impression. */
    public Impression imprimer(UUID id, String code) {
        ImpressionDecompte d = lecture.lire(id);
        return new Impression(d.code(), EtatImpression.imprimer(registre.etats(), code, droits, d));
    }
}
