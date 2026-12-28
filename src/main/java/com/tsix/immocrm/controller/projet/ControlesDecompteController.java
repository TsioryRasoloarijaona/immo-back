package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.domain.projet.ControleDecompte;
import com.tsix.immocrm.dto.projet.ControleDecompteDto;
import com.tsix.immocrm.dto.projet.ControlesDecomptesDto;
import com.tsix.immocrm.services.projet.ControlesDecompteService;
import com.tsix.immocrm.services.projet.FiltresDecomptes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

import static com.tsix.immocrm.web.PaginationDefaults.DEFAULT_PAGE_SIZE;

@Tag(name = "Projet")
@RestController
@RequestMapping("/api/projet/decomptes")
public class ControlesDecompteController {

    private final ControlesDecompteService service;

    public ControlesDecompteController(ControlesDecompteService service) {
        this.service = service;
    }

    @GetMapping("/{id}/controles")
    @Operation(summary = "Contrôles d'un décompte : anomalies relevées sur ses valeurs enregistrées")
    @ApiResponse(responseCode = "200", description = "Contrôles du décompte ; liste d'anomalies vide = rien à signaler.")
    @ApiResponse(responseCode = "404", description = "Décompte introuvable : id inconnu ou lot hors périmètre.",
            content = @Content)
    public ControleDecompteDto controle(
            @Parameter(description = "Identifiant du décompte (PrjWorkingOut.PKey).") @PathVariable UUID id) {
        return service.controle(id);
    }

    @GetMapping("/controles")
    @Operation(summary = "Contrôles des décomptes de la liste : mêmes filtres, décomptes en anomalie paginés")
    @ApiResponse(responseCode = "200", description = "Comptage par code et page des décomptes en anomalie.")
    @ApiResponse(responseCode = "400", description = "Filtre mal formé, gravite ou code inconnu, page < 0 ou size < 1.",
            content = @Content)
    public ControlesDecomptesDto controles(
            @ParameterObject @ModelAttribute FiltresDecomptes filtres,
            @Parameter(description = "Ne garder que les anomalies de cette gravité.")
            @RequestParam(required = false) ControleDecompte.Gravite gravite,
            @Parameter(description = "Ne garder que les anomalies de ces codes (répétable).")
            @RequestParam(required = false) Set<ControleDecompte.Code> codes,
            @Parameter(description = "Numéro de page, à partir de 0.") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Taille de page.") @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
        return service.controles(filtres, gravite, codes, page, size);
    }
}
