package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.domain.achat.SoldeDocumentAchat;
import com.tsix.immocrm.dto.achat.DocumentAchatDetailDto.LigneDocumentAchatDto;
import com.tsix.immocrm.dto.achat.RecapTvaAchatDto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Cumuls de la FICHE d'un bon de livraison : le BL et les BL antérieurs du même BC (FEATURE-imp4b « État 1 ») ;
 * totaux = montants stockés, solde = {@link SoldeDocumentAchat} du net cumulé.
 */
public record CumulLivraison(String bonCommande, List<LigneCumulee> lignes, List<RecapTvaAchatDto> recapTva,
                             BigDecimal montantHT, BigDecimal montantTVA, BigDecimal montantTTC, SoldeDocumentAchat solde) {

    /** Ligne du BL avec ses quantités commandée, antérieure, cumulée et ses totaux cumulés. */
    public record LigneCumulee(LigneDocumentAchatDto ligne, BigDecimal commande, BigDecimal anterieur, BigDecimal cumulee,
                               BigDecimal totalHT, BigDecimal totalTTC) {
    }
}
