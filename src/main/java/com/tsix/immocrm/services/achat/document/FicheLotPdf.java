package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.domain.projet.MontantsLot;
import com.tsix.immocrm.dto.projet.BlocAvanceDto;
import com.tsix.immocrm.dto.projet.BlocRetenueDto;
import com.tsix.immocrm.dto.projet.BlocRetenueDto.PartRetenueDto;
import com.tsix.immocrm.dto.projet.ColonneCoutDto;
import com.tsix.immocrm.dto.projet.ColonneRetenueDto;
import com.tsix.immocrm.dto.projet.ColonneSuiviDto;
import com.tsix.immocrm.dto.projet.FicheEtendueLotDto;
import com.tsix.immocrm.dto.projet.GeneralLotDto;
import com.tsix.immocrm.dto.projet.LotDetailDto;
import com.tsix.immocrm.dto.projet.LotListItemDto;
import com.tsix.immocrm.dto.projet.RetenueGarantieDto;
import com.tsix.immocrm.dto.projet.RetenuesLotDto;
import com.tsix.immocrm.dto.projet.SuiviLotDto.ColonnesSuiviDto;
import com.tsix.immocrm.dto.projet.TrioDto;
import com.tsix.immocrm.services.projet.FicheLot;
import org.openpdf.text.Document;
import org.openpdf.text.pdf.PdfPTable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static com.tsix.immocrm.services.achat.document.DecomptePdfRenderer.chiffres;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.cadre;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.coche;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.section;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.entete;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.nouvelleCellule;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/** Corps de la fiche lot imprimée (FEATURE-imp6-impression-lots.md 6b-1) : valeurs des DTO telles quelles, null = blanc. */
final class FicheLotPdf {

    private static final String HT = "HT";
    private static final String TTC = "TTC";
    private static final String EST_BASE = "Est. de base";
    private static final String EST_CONFIDENTIELLE = "Est. confidentielle";
    private static final String MARCHE = "Marché";
    private static final String TAUX = "Taux (%)";
    private static final String VALIDEE = "Validée";
    private static final String AVENANTS = "Avenants";
    private static final String REMBOURSEMENT = "Remboursement";
    private static final String DEBUT = "Début";
    private static final String FIN = "Fin";
    private static final String TAUX_MODELE = "Taux";
    private static final String EST_BASE_MODELE = "Est.de base";
    private static final String CONFIDENTIELLE = "Confidentielle";
    private static final String MARCHE_AJUSTE = "Marché ajusté";
    private static final String DECOMPTE = "Décompté";
    private static final String FACTURE = "Facturé";
    private static final String RETENUES = "Retenues";

    private FicheLotPdf() {
    }

    static void corps(Document doc, FicheLot fiche) {
        LotDetailDto lot = fiche.lot();
        enteteLot(doc, lot);
        general(doc, lot.general());
        suivi(doc, fiche);
        retenues(doc, fiche);
        dates(doc, lot);
        options(doc, fiche);
        section(doc, "Résiliation");
        champs(doc, List.of("Date", texte(lot.fiche().dateResiliation()), "Cause", texte(lot.fiche().causeResiliation())));
        section(doc, "AUTRES");
        ajouter(doc, paragraphe("Description détaillée : " + texte(lot.fiche().descriptionDetaillee()), NORMAL));
        ajouter(doc, paragraphe("Notes : " + texte(lot.lot().notes()), NORMAL));
        section(doc, "HISTORIQUE");
        // Pas de setHeaderRows : OpenPDF n'imprime pas un tableau réduit à son en-tête (lot sans historique).
        PdfPTable historique = cadre(3);
        List.of("Utilisateur", "Date", "Etat").forEach(t -> historique.addCell(entete(t)));
        fiche.historique().forEach(h -> List.of(texte(h.utilisateur()), texte(h.date()), texte(h.etat()))
                .forEach(v -> historique.addCell(nouvelleCellule(v, false, false))));
        ajouter(doc, historique);
    }

    private static void enteteLot(Document doc, LotDetailDto lot) {
        LotListItemDto l = lot.lot();
        FicheEtendueLotDto f = lot.fiche();
        section(doc, "ENTETE");
        champs(doc, List.of(
                "Catégorie", texte(l.categorieDescription()), "Type", texte(l.typeDescription()),
                "Statut", texte(l.statutDescription()), "Type de paiement", paiement(f.typePaiementLibelle(), lot.delaiPaiementJours()),
                "Avancement décompté", pourcent(f.avancementDecompte()), "Avancement facturé", pourcent(f.avancementFacture()),
                "Garantie (mois)", nombre(lot.garantieMois()), "", ""));
        ajouter(doc, chiffres(List.of("", DEBUT, "Durée (jours)", FIN), List.of(
                List.of(EST_BASE, texte(f.dateDebutBase()), texte(f.delaiBaseJours()), texte(f.dateFinBase())),
                List.of("Prévisionnelle", texte(lot.dateDebutPrevisionnelle()), texte(lot.delaiPrevisionnelJours()),
                        texte(lot.dateFinPrevisionnelle()))), 1));
    }

    private static void general(Document doc, GeneralLotDto g) {
        section(doc, "GENERAL");
        ajouter(doc, chiffres(List.of("", HT, TTC), List.of(
                trio(EST_BASE, g.estimationBase()),
                trio(EST_CONFIDENTIELLE, g.estimationConfidentielle()),
                trio(MARCHE, g.marche()),
                trio("Modification BDPF", g.modificationBdpf()),
                trio(MARCHE_AJUSTE, g.marcheAjuste())), 1));
        ColonneCoutDto p = g.coutPrevisionnel();
        ColonneCoutDto r = g.coutReel();
        List<List<String>> lignes = new ArrayList<>(List.of(
                couts("Bordereau", p, r, ColonneCoutDto::bordereau),
                couts("Approvisionnement", p, r, ColonneCoutDto::approvisionnement),
                couts("Dépassements", p, r, ColonneCoutDto::depassements),
                couts("Travaux supp.", p, r, ColonneCoutDto::travauxSupplementaires),
                couts("Fluctuations", p, r, ColonneCoutDto::fluctuations),
                couts(AVENANTS, p, r, ColonneCoutDto::avenants),
                couts("Coût total", p, r, ColonneCoutDto::total)));
        lignes.add(cout("Retenues non remboursables", p, r, ColonneCoutDto::retenueNonRemboursable));
        lignes.add(cout(REMBOURSEMENT, p, r, ColonneCoutDto::remboursement));
        lignes.add(cout("Régulation", p, r, ColonneCoutDto::regulation));
        lignes.add(cout("Net à payer", p, r, ColonneCoutDto::netAPayer));
        lignes.add(cout("Réglé", p, r, ColonneCoutDto::regle));
        lignes.add(cout("Reste", p, r, ColonneCoutDto::reste));
        ajouter(doc, chiffres(List.of("", "Coût prévisionnel HT", "Coût prévisionnel TTC", "Coût réel HT", "Coût réel TTC"),
                lignes, 1));
    }

    private static void suivi(Document doc, FicheLot fiche) {
        ColonnesSuiviDto c = fiche.suivi().colonnes();
        section(doc, "SUIVI");
        ajouter(doc, chiffres(List.of("", "Décompte", "Factures", "Avoirs"), List.of(
                colonnes("Montant HT", c, ColonneSuiviDto::montantHT),
                colonnes("TVA", c, ColonneSuiviDto::tva),
                colonnes("Montant TTC", c, ColonneSuiviDto::montantTTC),
                colonnes("Approvisionnement", c, ColonneSuiviDto::approTTC),
                colonnes("Dépassements", c, ColonneSuiviDto::depassementsTTC),
                colonnes("Travaux supp.", c, ColonneSuiviDto::travauxSuppTTC),
                colonnes("Fluctuations", c, ColonneSuiviDto::fluctuationsTTC),
                colonnes("Total", c, ColonneSuiviDto::totalTTC),
                colonnes(AVENANTS, c, ColonneSuiviDto::avenantsTTC),
                colonnes("Coût", c, ColonneSuiviDto::coutTTC),
                colonnes(RETENUES, c, ColonneSuiviDto::retenues),
                colonnes(REMBOURSEMENT, c, ColonneSuiviDto::remboursement),
                colonnes("Régulation", c, ColonneSuiviDto::regulation)), 1));
        BlocAvanceDto m = fiche.suivi().avanceMarche();
        BlocAvanceDto d = fiche.suivi().avanceDecompte();
        ajouter(doc, chiffres(List.of("", "Avance sur marché", "Avance sur décompte"), List.of(
                avances(TAUX, m, d, BlocAvanceDto::taux),
                avances(EST_BASE, m, d, BlocAvanceDto::estBase),
                avances(EST_CONFIDENTIELLE, m, d, BlocAvanceDto::confidentielle),
                avances(MARCHE, m, d, BlocAvanceDto::marche),
                avances(VALIDEE, m, d, BlocAvanceDto::validee),
                avances("Réglée", m, d, BlocAvanceDto::reglee),
                avances("Amortie", m, d, BlocAvanceDto::amortie),
                avances("Reste à amortir", m, d, BlocAvanceDto::resteAAmortir)), 1));
        RetenueGarantieDto rg = fiche.suivi().retenueGarantie();
        ajouter(doc, chiffres(List.of("Retenue de garantie", ""), List.of(
                List.of(TAUX, texte(rg.taux())),
                List.of(EST_BASE, texte(rg.estBase())),
                List.of(EST_CONFIDENTIELLE, texte(rg.confidentielle())),
                List.of(MARCHE_AJUSTE, texte(rg.marcheAjuste())),
                List.of(AVENANTS, texte(rg.retenueAvenantsFactures())),
                List.of("Factures", texte(rg.retenueFactures())),
                List.of("Retenue", texte(rg.retenue())),
                List.of(VALIDEE, texte(rg.validee())),
                List.of("Restituée", texte(rg.restituee())),
                List.of("Reste à restituer", texte(rg.resteARestituer()))), 1));
        ajouter(doc, chiffres(List.of("À rembourser", ""), List.of(
                List.of("À rembourser", texte(rg.aRembourser())),
                List.of(REMBOURSEMENT, texte(rg.remboursement())),
                List.of("Gestionnaire du compte prorata", texte(rg.gestionnaireCompteProrata()))), 1));
    }

    // Libellés et erreurs du modèle OMRAN repris tels quels (voir FEATURE-imp6-impression-lots.md IMP-6b-2).
    private static void retenues(Document doc, FicheLot fiche) {
        RetenuesLotDto r = fiche.suivi().retenues();
        BlocRetenueDto p = r.compteProrata();
        section(doc, RETENUES);
        blocRetenue(doc, "Compte prorata", p, texte(p.facture().cumul()), List.of(
                List.of(TAUX_MODELE, enPourcent(p.taux())),
                List.of(EST_BASE_MODELE, enPourcent(fiche.lot().tauxAvance())),
                List.of(CONFIDENTIELLE, texte(p.confidentielle())),
                List.of(MARCHE_AJUSTE, texte(p.marcheAjuste()))));
        assurance(doc, "Assurance décénale", r.assuranceDecennale(), "");
        assurance(doc, "Assurance TRC", r.assuranceTrc(), texte(r.assuranceTrc().estBase()));
        ColonneRetenueDto d = r.decompte();
        ColonneRetenueDto f = r.facture();
        ajouter(doc, chiffres(List.of("", DECOMPTE, FACTURE), List.of(
                List.of("Retenue forfaitaire", texte(d.retenueForfaitaire()), texte(f.retenueForfaitaire())),
                List.of("Pénalité compte prorata", "", texte(f.penaliteCompteProrata())),
                List.of("Pénalité RG", "", texte(f.penaliteRg())),
                List.of("Bloquage RG", texte(d.blocageRg()), texte(f.blocageRg())),
                List.of("Pénalité avance", texte(d.penaliteAvance()), texte(f.penaliteAvance())),
                List.of(RETENUES, texte(d.retenues()), texte(f.retenues()))), 1));
    }

    /** {@code estBase} vide pour le bloc DEC : le modèle lie au bloc DEC une colonne absente de la vue, OMRAN y imprime une case vide. */
    private static void assurance(Document doc, String titre, BlocRetenueDto b, String estBase) {
        blocRetenue(doc, titre, b, texte(b.decompte().avenant()), List.of(
                List.of(TAUX_MODELE, enPourcent(b.taux())),
                List.of("Cote-part", texte(b.quotePart())),
                List.of(EST_BASE_MODELE, estBase),
                List.of(CONFIDENTIELLE, texte(b.assuranceEstimee())),
                List.of(MARCHE_AJUSTE, texte(b.marcheAjuste()))));
    }

    /** Colonne gauche du bloc à côté des lignes Montant / Avenant / Total décomptées et facturées. */
    private static void blocRetenue(Document doc, String titre, BlocRetenueDto b, String avenantDecompte,
                                    List<List<String>> gauche) {
        PartRetenueDto d = b.decompte();
        PartRetenueDto f = b.facture();
        List<List<String>> centre = List.of(
                List.of("Montant", texte(d.total()), texte(f.total())),
                List.of("Avenant", avenantDecompte, texte(f.avenant())),
                List.of("Total", texte(d.cumul()), texte(f.cumul())));
        List<List<String>> lignes = new ArrayList<>();
        for (int i = 0; i < gauche.size(); i++) {
            List<String> ligne = new ArrayList<>(gauche.get(i));
            ligne.addAll(i < centre.size() ? centre.get(i) : List.of("", "", ""));
            lignes.add(ligne);
        }
        ajouter(doc, chiffres(List.of(titre, "", "", DECOMPTE, FACTURE), lignes, 1));
    }

    private static void options(Document doc, FicheLot fiche) {
        LotDetailDto lot = fiche.lot();
        FicheEtendueLotDto f = lot.fiche();
        section(doc, "OPTIONS");
        champs(doc, List.of(
                "Variation dans la masse", enPourcent(f.variationMassePct()),
                "Taux de remboursement des  appros", enPourcent(f.tauxRemboursementApproPct()),
                "Total des points pour la décomposition", texte(f.totalPoints()),
                "TVA", enPourcent(lot.tvaDefaut())));
        // Colonne liée à chaque case dans le modèle, pas celle que suggère le libellé (réponse du manager n° 2).
        boolean retenueTravaux = f.retenueSurTravauxSupp();
        List.of(coche(lot.avecDecomposition()) + " Avec décomposition",
                coche(fiche.suivi().retenueGarantie().gestionnaireCompteProrata())
                        + " Appliquer le remise sur les travaux supplémentaires",
                coche(f.remiseSurTravauxSupp()) + " Appliquer le retenue sur les travaux supplémentaires",
                coche(retenueTravaux) + " Bloquer de la restitution de la retenue de garantie",
                coche(retenueTravaux) + " Multi-fournisseurs",
                coche(f.avancementSurQuantites())
                        + " Saisie des décomptes basée sur les quantités exécutées (sinon sur le cumul)",
                coche(f.avancementParLigne())
                        + " Possibilité de saisir l'avancement (sinon le coefficient ) par ligne de décompte")
                .forEach(c -> ajouter(doc, paragraphe(c, NORMAL)));
    }

    private static void dates(Document doc, LotDetailDto lot) {
        FicheEtendueLotDto f = lot.fiche();
        section(doc, "DATES");
        champs(doc, List.of(
                "Lancement de l'appel d'offres", texte(lot.dateLancementAppelOffres()),
                "Retrait des dossiers", texte(lot.dateRetraitDossiers()),
                "Échéance de remise des offres", texte(lot.dateEcheanceRemiseOffres()),
                "Report de l'appel d'offres", texte(f.dateReportAppelOffres()),
                "Ouverture des plis", texte(lot.dateOuverturePlis()),
                "Rapport de dépouillement", texte(f.dateRapportDepouillement()),
                "Signature du marché", texte(lot.dateSignatureMarche()),
                "Adjudication", texte(lot.dateAdjudication()),
                "Ordre de service", texte(lot.dateOrdreService()),
                "Lancement des travaux", texte(lot.dateLancementTravaux()),
                "Achèvement des travaux", texte(f.dateAchevementTravaux()),
                "Recollement", texte(f.dateRecollement())));
    }

    /** Couples libellé / valeur, deux par ligne. */
    private static void champs(Document doc, List<String> couples) {
        PdfPTable table = cadre(4);
        for (int i = 0; i < couples.size(); i += 2) {
            table.addCell(entete(couples.get(i)));
            table.addCell(nouvelleCellule(couples.get(i + 1), false, false));
        }
        table.completeRow();
        ajouter(doc, table);
    }

    private static List<String> trio(String libelle, TrioDto t) {
        return List.of(libelle, texte(t.ht()), texte(t.ttc()));
    }

    private static List<String> couts(String libelle, ColonneCoutDto p, ColonneCoutDto r, Function<ColonneCoutDto, TrioDto> ligne) {
        TrioDto prevu = ligne.apply(p);
        TrioDto reel = ligne.apply(r);
        return List.of(libelle, texte(prevu.ht()), texte(prevu.ttc()), texte(reel.ht()), texte(reel.ttc()));
    }

    private static List<String> cout(String libelle, ColonneCoutDto p, ColonneCoutDto r, Function<ColonneCoutDto, BigDecimal> champ) {
        return List.of(libelle, "", texte(champ.apply(p)), "", texte(champ.apply(r)));
    }

    private static List<String> colonnes(String libelle, ColonnesSuiviDto c, Function<ColonneSuiviDto, BigDecimal> champ) {
        return List.of(libelle, texte(champ.apply(c.decomptes())), texte(champ.apply(c.factures())), texte(champ.apply(c.avoirs())));
    }

    private static List<String> avances(String libelle, BlocAvanceDto m, BlocAvanceDto d, Function<BlocAvanceDto, BigDecimal> champ) {
        return List.of(libelle, texte(champ.apply(m)), texte(champ.apply(d)));
    }

    private static String paiement(String type, Integer delaiJours) {
        return delaiJours == null ? texte(type) : texte(type) + " sur " + delaiJours + " jours";
    }

    private static String pourcent(BigDecimal fraction) {
        return fraction == null ? "" : texte(MontantsLot.pourcentage(fraction)) + " %";
    }

    private static String enPourcent(BigDecimal pct) {
        return pct == null ? "" : texte(pct) + " %";
    }

    private static String nombre(BigDecimal valeur) {
        return valeur == null ? "" : valeur.stripTrailingZeros().toPlainString();
    }
}
