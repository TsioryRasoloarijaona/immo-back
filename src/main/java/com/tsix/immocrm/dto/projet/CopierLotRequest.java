package com.tsix.immocrm.dto.projet;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

// Aucune contrainte Bean Validation : droit et existence du lot sont contrôlés avant le corps (403/404 avant 400).
@Schema(description = "Valeurs de la copie d'un lot, toutes facultatives ; un champ absent ou null garde la valeur par défaut.")
public record CopierLotRequest(
        @Schema(description = "Désignation de la copie, non vide ; par défaut « <désignation source> (Copie) ».", maxLength = 255)
        String description,
        @Schema(description = "Catégorie (StlCategory.PKey) ; par défaut celle du lot source.") UUID categorieId,
        @Schema(description = "Type de lot (PrjMarketType.PKey) ; par défaut celui du lot source.") UUID typeId,
        @Schema(description = "Fournisseur (CfgTier.PKey) ; par défaut vidé, sauf lot multi-fournisseur.") UUID fournisseurId
) {
}
