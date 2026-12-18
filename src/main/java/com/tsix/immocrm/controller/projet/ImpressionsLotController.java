package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.services.achat.ImpressionsLotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Projet")
@RestController
@RequestMapping("/api/projet/lots/{id}/impressions")
public class ImpressionsLotController {

    private static final String ID_LOT = "Id du lot (PrjMarket.PKey).";

    private final ImpressionsLotService impressions;

    public ImpressionsLotController(ImpressionsLotService impressions) {
        this.impressions = impressions;
    }

    @GetMapping
    @Operation(summary = "Impressions proposées pour un lot, selon son statut et le droit d'impression du compte")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "États imprimables, dans l'ordre OMRAN ; vide sans droit."),
            @ApiResponse(responseCode = "404", description = "Lot introuvable ou hors périmètre (même règle que la fiche).",
                    content = @Content)
    })
    public List<ImpressionDisponibleDto> lister(@Parameter(description = ID_LOT) @PathVariable UUID id) {
        return impressions.lister(id);
    }

    @GetMapping("/{code}.pdf")
    @Operation(summary = "Impression d'un lot par code d'état (PDF inline)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "PDF.", content = @Content(mediaType = "application/pdf")),
            @ApiResponse(responseCode = "403", description = "Droit d'impression des lots absent.", content = @Content),
            @ApiResponse(responseCode = "404", description = "Lot introuvable ou hors périmètre, ou code inconnu ou masqué.",
                    content = @Content)
    })
    public ResponseEntity<byte[]> imprimer(@Parameter(description = ID_LOT) @PathVariable UUID id,
                                           @Parameter(description = "Code de l'impression (voir la liste).",
                                                   example = "comparatif")
                                           @PathVariable String code) {
        return impressions.imprimer(id, code).reponse(code);
    }
}
