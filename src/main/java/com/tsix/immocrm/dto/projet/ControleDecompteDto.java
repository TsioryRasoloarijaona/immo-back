package com.tsix.immocrm.dto.projet;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

@Schema(description = "Contrôles d'un décompte : son identité et ses anomalies, ERREUR d'abord ; liste vide = rien à signaler.")
public record ControleDecompteDto(
        @Schema(description = "Identifiant du décompte (PrjWorkingOut.PKey).") UUID decompteId,
        @Schema(description = "Code du décompte.") String code,
        @Schema(description = "Code du lot (marché).") String lotCode,
        @Schema(description = "Code du projet du lot.") String projetCode,
        @Schema(description = "Fournisseur du décompte, à défaut celui du lot.") String fournisseurNom,
        @Schema(description = "Code de la facture du décompte (PrjWorkingOut.BuyDocumentId), null si non facturé.")
        String factureCode,
        @Schema(description = "true si le décompte n'est plus modifiable (facturé, référencé par une pièce, pas le dernier).")
        boolean verrouille,
        @Schema(description = "Anomalies, ERREUR d'abord.") List<AnomalieDto> anomalies) {

    public ControleDecompteDto restreint(Predicate<AnomalieDto> garde) {
        return new ControleDecompteDto(decompteId, code, lotCode, projetCode, fournisseurNom, factureCode, verrouille,
                anomalies.stream().filter(garde).toList());
    }
}
