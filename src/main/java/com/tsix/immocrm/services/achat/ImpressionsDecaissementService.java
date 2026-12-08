package com.tsix.immocrm.services.achat;

import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.services.achat.PaiementApprouveService.Impression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Impressions d'un décaissement (FEATURE-imp2-impression-reglements.md R1-R3). */
@Service
@Transactional(readOnly = true)
public class ImpressionsDecaissementService {

    public List<ImpressionDisponibleDto> lister(UUID id) {
        throw new UnsupportedOperationException();
    }

    public Impression imprimer(UUID id, String code) {
        throw new UnsupportedOperationException();
    }
}
