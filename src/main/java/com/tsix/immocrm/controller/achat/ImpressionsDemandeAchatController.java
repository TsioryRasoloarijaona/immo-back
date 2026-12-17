package com.tsix.immocrm.controller.achat;

import com.tsix.immocrm.dto.achat.ImpressionDisponibleDto;
import com.tsix.immocrm.services.achat.ImpressionsDiaService;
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

@Tag(name = "Achat")
@RestController
@RequestMapping("/api/achat/demandes-achat/{id}/impressions")
public class ImpressionsDemandeAchatController {

    private static final String ID_DEMANDE = "Id de la demande (BuySelection.PKey).";

    private final ImpressionsDiaService impressions;

    public ImpressionsDemandeAchatController(ImpressionsDiaService impressions) {
        this.impressions = impressions;
    }

    @GetMapping
    @Operation(summary = "Impressions proposées pour une demande d'achat (DIA)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "États imprimables, dans l'ordre OMRAN ; vide sans droit."),
            @ApiResponse(responseCode = "404", description = "Demande introuvable ou hors périmètre (même règle que la fiche).",
                    content = @Content)
    })
    public List<ImpressionDisponibleDto> lister(@Parameter(description = ID_DEMANDE) @PathVariable UUID id) {
        return impressions.lister(id);
    }

    @GetMapping("/{code}.pdf")
    @Operation(summary = "Impression d'une demande d'achat par code d'état (PDF inline)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "PDF.", content = @Content(mediaType = "application/pdf")),
            @ApiResponse(responseCode = "403", description = "Droit d'impression ou de confidentialité absent.",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "Demande introuvable ou hors périmètre, code inconnu ou non proposé.",
                    content = @Content)
    })
    public ResponseEntity<byte[]> imprimer(@Parameter(description = ID_DEMANDE) @PathVariable UUID id,
                                           @Parameter(description = "Code de l'impression (voir la liste).", example = "fiche")
                                           @PathVariable String code) {
        return impressions.imprimer(id, code).reponse(code);
    }
}
