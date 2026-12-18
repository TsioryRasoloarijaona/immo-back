package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.dto.projet.LotDetailDto;
import com.tsix.immocrm.dto.projet.SuiviLotDto;

import java.time.LocalDate;
import java.util.List;

/** Données de la fiche lot imprimée : celles de GET /api/projet/lots/{id} et /suivi, plus l'historique (FEATURE-imp6 6b-1). */
public record FicheLot(LotDetailDto lot, SuiviLotDto suivi, List<Historique> historique) {

    /** Ligne de StrHistory du lot (libellés dénormalisés, utilisateur possiblement absent). */
    public record Historique(String utilisateur, LocalDate date, String etat) {
    }
}
