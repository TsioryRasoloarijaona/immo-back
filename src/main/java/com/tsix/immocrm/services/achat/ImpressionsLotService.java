package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.services.achat.PaiementApprouveService.Impression;
import com.tsix.immocrm.services.droits.DroitsOmran;
import com.tsix.immocrm.services.projet.ImpressionLot;
import com.tsix.immocrm.services.projet.LectureImpressionLot;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Impressions d'un lot (FEATURE-imp6-impression-lots.md 6a). */
@Service
@Transactional(readOnly = true)
public class ImpressionsLotService {

    private final LectureImpressionLot lecture;
    private final DroitsOmran droits;
    private final RegistreImpressionsLot registre;

    ImpressionsLotService(LectureImpressionLot lecture, DroitsOmran droits, RegistreImpressionsLot registre) {
        this.lecture = lecture;
        this.droits = droits;
        this.registre = registre;
    }

    /** 404 si invisible ; sinon les états proposés pour le statut dont le compte porte le droit (jamais 403). */
    public List<ImpressionDisponibleDto> lister(UUID id) {
        return EtatImpression.permis(registre.proposes(lecture.lire(id)), droits);
    }

    /** Ordre des refus : 404 lot → 404 code inconnu ou masqué par le statut → 403 droit d'impression. */
    public Impression imprimer(UUID id, String code) {
        ImpressionLot lot = lecture.lire(id);
        return new Impression(lot.code(), EtatImpression.imprimer(registre.proposes(lot), code, droits, lot));
    }
}
