package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.exceptions.ForbiddenException;
import com.tsix.immocrm.exceptions.ResourceNotFoundException;
import com.tsix.immocrm.services.achat.PaiementApprouveService.Impression;
import com.tsix.immocrm.services.achat.demandes.ImpressionDia;
import com.tsix.immocrm.services.achat.demandes.LectureImpressionDia;
import com.tsix.immocrm.services.droits.DroitsOmran;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Impressions d'une DIA (FEATURE-imp5b-impression-dia.md). */
@Service
@Transactional(readOnly = true)
public class ImpressionsDiaService {

    static final String DROIT_CONFIDENTIEL = "Yes.Buy.Front.CallOfTender.BuySelectionList.IsConfidential";

    private final LectureImpressionDia lecture;
    private final DroitsOmran droits;
    private final RegistreImpressionsDia registre;

    ImpressionsDiaService(LectureImpressionDia lecture, DroitsOmran droits, RegistreImpressionsDia registre) {
        this.lecture = lecture;
        this.droits = droits;
        this.registre = registre;
    }

    /** 404 si invisible ; [] si confidentielle sans droit ; sinon les états proposés dont le compte porte le droit. */
    public List<ImpressionDisponibleDto> lister(UUID id) {
        ImpressionDia dia = lecture.lire(id);
        if (!confidentialiteLevee(dia)) {
            return List.of();
        }
        return EtatImpression.permis(registre.proposes(dia), droits, dia);
    }

    /** Ordre des refus : 404 DIA → 404 code inconnu ou non proposé → 403 confidentielle ou sans droit d'impression. */
    public Impression imprimer(UUID id, String code) {
        ImpressionDia dia = lecture.lire(id);
        List<EtatImpression<ImpressionDia>> proposes = registre.proposes(dia);
        if (proposes.stream().noneMatch(e -> e.code().equals(code))) {
            throw new ResourceNotFoundException("Impression « " + code + " » non proposée");
        }
        if (!confidentialiteLevee(dia)) {
            throw new ForbiddenException("Vous n'avez pas le droit d'effectuer cette action.");
        }
        return new Impression(dia.fiche().code(), EtatImpression.imprimer(proposes, code, droits, dia));
    }

    private boolean confidentialiteLevee(ImpressionDia dia) {
        return !dia.fiche().confidentielle() || droits.parmi(DROIT_CONFIDENTIEL).contains(DROIT_CONFIDENTIEL);
    }
}
