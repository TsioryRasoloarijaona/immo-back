package com.tsix.immocrm.services.projet;

import com.tsix.immocrm.domain.projet.CumulsDecompte;
import com.tsix.immocrm.dto.projet.DecompteDetailDto;
import com.tsix.immocrm.dto.projet.TrioDto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Tout ce que les trois impressions d'un décompte lisent, chargé une fois (FEATURE-imp3-impression-decomptes.md R4).
 * {@code arbre} : groupes puis lignes en ordre d'affichage, sans le groupe racine du lot ; {@code comparatif} : même
 * forme, une ligne par ligne du bordereau du lot (exécuté 0 sans ligne de décompte).
 */
public record ImpressionDecompte(DecompteDetailDto fiche, EnTete entete, TrioDto marche, CumulsDecompte cumuls,
                                 Retenues retenues, List<Rang> arbre, List<Paiement> paiements, BigDecimal tvaLot,
                                 List<Rang> comparatif) {

    public record EnTete(String societe, String projet, String description) {
    }

    /** Retenues cumulées des décomptes de numéro ≤ n, au TTC. */
    public record Retenues(BigDecimal dec, BigDecimal trc, BigDecimal prorata) {
    }

    /**
     * Ligne du décompte : quantités antérieure et de la période, prévu du comparatif (devis retenu sinon bordereau),
     * Total HT cumulé ; {@code groupe} nul = sans chapitre.
     */
    public record Ligne(String code, String description, String unite, BigDecimal coefficient, BigDecimal quantiteMarche,
                        BigDecimal quantiteAnterieure, BigDecimal quantite, BigDecimal prixHT, BigDecimal tva,
                        BigDecimal totalHT, UUID groupe, BigDecimal quantitePrevue, BigDecimal prixPrevu) {

        public BigDecimal quantiteCumulee() {
            return z(quantiteAnterieure).add(z(quantite));
        }
    }

    /** Rang de l'arbre : un groupe ({@code ligne} nulle, total = Σ de ses descendants) ou une ligne. */
    public record Rang(int niveau, UUID groupe, String code, String description, Ligne ligne, BigDecimal totalHT) {
    }

    public record Paiement(LocalDate date, String description, BigDecimal aPayer, BigDecimal paye) {
    }

    /** Total HT du groupe racine du lot : Σ des rangs de premier niveau. */
    public BigDecimal totalHT() {
        return ArbreDecompte.total(arbre, 0);
    }

    public String code() {
        return fiche.decompte().code();
    }

    /** « DECOMPTE N° n et dernier DU d » si dernier, sinon « DECOMPTE PROVISOIRE N° n DU d ». */
    public String titre(String date) {
        String numero = fiche.decompte().numero() == null ? "" : fiche.decompte().numero().toString();
        return fiche.decompte().dernier() ? "DECOMPTE N° " + numero + " et dernier DU " + date
                : "DECOMPTE PROVISOIRE N° " + numero + " DU " + date;
    }

    static BigDecimal z(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
