package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.dto.tresorerie.DecaissementFicheDto;
import com.tsix.immocrm.services.achat.PaiementApprouveService.Impression;
import com.tsix.immocrm.services.droits.DroitsOmran;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Impressions d'un décaissement (FEATURE-imp2-impression-reglements.md R1-R3). */
@Service
@Transactional(readOnly = true)
public class ImpressionsDecaissementService {

    private final TresorerieService tresorerie;
    private final DroitsOmran droits;
    private final RegistreImpressionsDecaissement registre;

    ImpressionsDecaissementService(TresorerieService tresorerie, DroitsOmran droits,
                                   RegistreImpressionsDecaissement registre) {
        this.tresorerie = tresorerie;
        this.droits = droits;
        this.registre = registre;
    }

    /** 403 sans droit d'écran, 404 si invisible ; sinon les états dont le compte porte le droit (jamais 403). */
    public List<ImpressionDisponibleDto> lister(UUID id) {
        tresorerie.decaissement(id);
        return EtatImpression.permis(registre.etats(), droits);
    }

    /** Ordre des refus : 403 / 404 de la fiche → 404 (code non proposé) → 403 (droit d'impression). */
    public Impression imprimer(UUID id, String code) {
        DecaissementFicheDto fiche = tresorerie.decaissement(id);
        return new Impression(fiche.saisie().reference(), EtatImpression.imprimer(registre.etats(), code, droits, fiche));
    }
}
