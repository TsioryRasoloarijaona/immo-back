package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto;
import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.services.achat.PaiementApprouveService.Impression;
import com.tsix.immocrm.services.droits.DroitsOmran;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Impressions d'une pièce d'achat (FEATURE-imp1-impression-factures.md R1-R3). */
@Service
@Transactional(readOnly = true)
public class ImpressionsAchatService {

    private final FicheAchatService fiches;
    private final DroitsOmran droits;
    private final RegistreImpressionsAchat registre;

    ImpressionsAchatService(FicheAchatService fiches, DroitsOmran droits, RegistreImpressionsAchat registre) {
        this.fiches = fiches;
        this.droits = droits;
        this.registre = registre;
    }

    /** 404 si la pièce est invisible ; sinon les états dont le compte porte le droit (vide, jamais 403). */
    public List<ImpressionDisponibleDto> lister(UUID id) {
        DocumentAchatDetailDto fiche = fiches.fiche(id);
        return EtatImpression.permis(registre.etats(fiche.document().nature()), droits, fiche);
    }

    /** Ordre des refus : 404 (pièce invisible) → 404 (code non proposé pour la nature) → 403 (droit). */
    public Impression imprimer(UUID id, String code) {
        DocumentAchatDetailDto fiche = fiches.fiche(id);
        return new Impression(fiche.document().code(),
                EtatImpression.imprimer(registre.etats(fiche.document().nature()), code, droits, fiche));
    }
}
