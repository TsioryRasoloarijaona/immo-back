package com.tsix.immocrm.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Lignes écartées de la copie : logique pure, {@link RemonteeLecture#predicatPerimetre} est statique. */
class RemonteePerimetreTest {

    /** Un règlement d'achat ({@code BuyDocumentId}) est copié : {@code BuyDocument} l'est aussi. */
    @Test
    void stlSettlementLine_exclutLocationEtStlDocument_pasLAchat() {
        assertThat(RemonteeLecture.predicatPerimetre("StlSettlementLine"))
                .isEqualTo("[RntDocumentId] IS NULL AND [StlDocumentId] IS NULL");
    }

    /** Écarter une ligne dont le parent est copié la perd sans erreur (FIX-synchro-lignes-hors-perimetre.md). */
    @Test
    void aucuneExclusion_versUneTableCopiee() {
        List<String> tablesParentes = RemonteeLecture.COLONNES_HORS_PERIMETRE.values().stream().flatMap(List::stream)
                .map(colonne -> colonne.replaceFirst("Id$", "")).toList();

        assertThat(tablesParentes).isNotEmpty().doesNotContainAnyElementsOf(CollecteurLignesEcrites.ORDRE_CLES_ETRANGERES);
    }

    @Test
    void tableSansExclusion_renvoieNull() {
        assertThat(RemonteeLecture.predicatPerimetre("CfgTier")).isNull();
        assertThat(RemonteeLecture.predicatPerimetre("ComProspection")).isNull();
        assertThat(RemonteeLecture.predicatPerimetre("StlSettlement")).isNull();
    }
}
