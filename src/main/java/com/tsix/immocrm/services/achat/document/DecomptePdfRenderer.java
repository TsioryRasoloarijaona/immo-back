package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.domain.projet.CumulsDecompte;
import com.tsix.immocrm.domain.projet.CumulsDecompte.Montant;
import com.tsix.immocrm.dto.projet.DecompteDetailDto;
import com.tsix.immocrm.dto.projet.DecompteListItemDto;
import com.tsix.immocrm.dto.projet.RetenueDecompteDto;
import com.tsix.immocrm.dto.projet.TrioDto;
import com.tsix.immocrm.services.projet.ImpressionDecompte;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Ligne;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Paiement;
import com.tsix.immocrm.services.projet.ImpressionDecompte.Rang;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.Document;
import org.openpdf.text.PageSize;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.cadre;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.section;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.titre;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.SECTION;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.entete;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.nouvelleCellule;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/** Rendus PDF d'un décompte : fiche, cumul HT par groupe, comparatif (FEATURE-imp3-impression-decomptes.md R4). */
@Component
public class DecomptePdfRenderer {

    private static final String CODE = "Code";
    private static final String DESIGNATION = "Désignation";
    private static final String TOTAL_HT = "Total HT";
    private static final String RETRAIT = "   ";
    private static final String UNITE = "Unité";
    private static final String PU_HT = "PU HT";
    private static final String TVA = "TVA";
    private static final String NUMERO = "N°";
    private static final String RETENUES_FORFAITAIRES = "Retenues forfaitaires";
    private static final String PREVUS = "Prévus";
    private static final String EN_PLUS = "En plus";
    private static final String EN_MOINS = "En moins";
    private static final List<String> COMPARATIF_SOUS_ENTETES = List.of(PREVUS, "Exécutés", EN_PLUS, EN_MOINS, PREVUS,
            "Exécutés", PREVUS, "Faites", EN_PLUS, EN_MOINS);

    private final Clock horloge;

    public DecomptePdfRenderer(Clock horlogeMetier) {
        this.horloge = horlogeMetier;
    }

    public byte[] fiche(ImpressionDecompte d) {
        TrioDto m = d.marche() == null ? new TrioDto(null, null, null) : d.marche();
        return rendre(PageSize.A4, d, List.of(marche("HT", m.ht()), marche(TVA, m.tva()), marche("TTC", m.ttc())),
                doc -> {
            DecompteDetailDto f = d.fiche();
            section(doc, "Situation des travaux");
            ajouter(doc, chiffres(List.of(CODE, DESIGNATION, UNITE, "Qté totale", "Av. %", "Qté réalisée", PU_HT, TVA,
                    TOTAL_HT), d.arbre().stream().map(DecomptePdfRenderer::situation).toList(), 3));
            articles(doc, "Approvisionnements", f.approvisionnements().stream()
                    .filter(a -> z(a.quantite()).signum() != 0)
                    .map(a -> new Article(texte(a.ordre()), a.code(), a.designation(), a.unite(), a.quantite(),
                            a.prixUnitaireHT(), a.tauxTVA(), a.montantHT(), a.montantTTC())).toList(), List.of());
            List<Article> extras = new ArrayList<>();
            f.extras().forEach(e -> extras.add(new Article(String.valueOf(extras.size() + 1), e.code(), e.designation(),
                    e.unite(), e.quantite(), e.prixUnitaireHT(), e.tauxTVA(), e.montantHT(), e.montantTTC())));
            articles(doc, "Travaux supplémentaire", extras, List.of(List.of("", "% par rapport au marché", "", "", "",
                    "", "", pourcent(ratio(d.cumuls().cumulExtras().ttc(), m.ttc()).movePointRight(2)))));
            retenuesForfaitaires(doc, f.retenues());
            section(doc, "Résultat du métré");
            ajouter(doc, chiffres(List.of(CODE, DESIGNATION, UNITE, PU_HT, "Qté n-1", "Qté n", "Qté Mois", TOTAL_HT),
                    d.arbre().stream().map(DecomptePdfRenderer::metre).toList(), 3));
            section(doc, "Résultat du décompte");
            ajouter(doc, chiffres(List.of(DESIGNATION, "MHT", TVA, "MTTC"), resultat(d), 1));
            section(doc, "Etat des paiements des décomptes");
            ajouter(doc, etatPaiements(d.paiements()));
        });
    }

    public byte[] cumulGroupes(ImpressionDecompte d) {
        BigDecimal ht = d.marche() == null ? null : d.marche().ht();
        return rendre(PageSize.A4, d, List.of(marche("HT", ht)), doc -> {
            DecompteListItemDto t = d.fiche().decompte();
            List<List<String>> lignes = new ArrayList<>();
            lignes.add(List.of(texte(t.lotCode()), texte(t.lotDescription()), texte(d.totalHT())));
            d.arbre().stream().filter(rang -> rang.ligne() == null).forEach(rang -> lignes.add(List.of(
                    RETRAIT.repeat(rang.niveau() + 1) + texte(rang.code()), texte(rang.description()),
                    texte(rang.totalHT()))));
            section(doc, "CUMUL HT PAR GROUPE");
            ajouter(doc, chiffres(List.of(CODE, DESIGNATION, TOTAL_HT), lignes, 2));
        });
    }

    public byte[] comparatif(ImpressionDecompte d) {
        return rendre(PageSize.A4.rotate(), d, List.of(), doc -> chapitres(doc, d.comparatif(), BigDecimal::abs));
    }

    /**
     * Corps du comparatif, partagé avec l'impression du lot : un tableau par chapitre, « Sans chapitre » en dernier.
     * {@code quantiteMoins} : le décompte imprime la quantité « Moins » en valeur absolue, le lot avec son signe (spec 6a).
     */
    static void chapitres(Document doc, List<Rang> comparatif, UnaryOperator<BigDecimal> quantiteMoins) {
        List<Rang> groupes = comparatif.stream().filter(rang -> rang.ligne() == null).toList();
        List<Ligne> lignes = comparatif.stream().map(Rang::ligne).filter(Objects::nonNull).toList();
        Set<UUID> connus = groupes.stream().map(Rang::groupe).collect(Collectors.toSet());
        for (Rang g : groupes) {
            chapitre(doc, texte(g.description()), lignes.stream().filter(l -> g.groupe().equals(l.groupe())).toList(),
                    quantiteMoins);
        }
        chapitre(doc, "Sans chapitre", lignes.stream()
                .filter(l -> l.groupe() == null || !connus.contains(l.groupe())).toList(), quantiteMoins);
    }

    /** Tableau de l'état des paiements, partagé avec l'impression du lot. */
    static PdfPTable etatPaiements(List<Paiement> paiements) {
        return chiffres(List.of("Date", "Description", "A payer", "Payé", "Solde"), paiements(paiements), 2);
    }

    private byte[] rendre(Rectangle page, ImpressionDecompte d, List<String> marche, Consumer<Document> corps) {
        return MiseEnPagePdf.rendre(page, MiseEnPagePdf.editeLe(horloge), doc -> {
            ImpressionDecompte.EnTete e = d.entete();
            DecompteListItemDto t = d.fiche().decompte();
            ajouter(doc, paragraphe("ENTITE : " + texte(e.societe()), SECTION));
            ajouter(doc, paragraphe("PROJET : " + texte(e.projet()), NORMAL));
            ajouter(doc, paragraphe("CODE LOT : " + texte(t.lotCode()), NORMAL));
            ajouter(doc, paragraphe("LOT : " + texte(t.lotDescription()), NORMAL));
            ajouter(doc, paragraphe("ENTREPRISE : " + texte(t.fournisseurNom()), NORMAL));
            ajouter(doc, paragraphe("DECOMPTE : " + texte(e.description()), NORMAL));
            marche.forEach(ligne -> ajouter(doc, paragraphe(ligne, NORMAL)));
            titre(doc, d.titre(texte(t.dateDocument())));
            corps.accept(doc);
        });
    }

    private static String marche(String nature, BigDecimal montant) {
        return "MONTANT MARCHE " + nature + " : " + texte(montant);
    }

    /** Tableau dont les colonnes à partir de {@code premiereChiffree} sont alignées à droite. */
    private static PdfPTable chiffres(List<String> entetes, List<List<String>> lignes, int premiereChiffree) {
        PdfPTable table = cadre(entetes.size());
        table.setHeaderRows(1);
        entetes.forEach(t -> table.addCell(entete(t)));
        remplir(table, lignes, premiereChiffree);
        return table;
    }

    private static void remplir(PdfPTable table, List<List<String>> lignes, int premiereChiffree) {
        lignes.forEach(l -> {
            for (int i = 0; i < l.size(); i++) {
                table.addCell(nouvelleCellule(l.get(i), i >= premiereChiffree, false));
            }
        });
    }

    private static List<String> situation(Rang rang) {
        String code = RETRAIT.repeat(rang.niveau()) + texte(rang.code());
        Ligne l = rang.ligne();
        if (l == null) {
            return List.of(code, texte(rang.description()), "", "", "", "", "", "", texte(rang.totalHT()));
        }
        String tva = l.tva() == null ? "" : pourcent(l.tva().movePointRight(2));
        return List.of(code, designation(l), texte(l.unite()), texte(l.quantiteMarche()),
                pourcent(ratio(l.quantiteCumulee(), l.quantiteMarche()).movePointRight(2)), texte(l.quantiteCumulee()),
                texte(l.prixHT()), tva, texte(l.totalHT()));
    }

    private static List<String> metre(Rang rang) {
        String code = RETRAIT.repeat(rang.niveau()) + texte(rang.code());
        Ligne l = rang.ligne();
        if (l == null) {
            return List.of(code, texte(rang.description()), "", "", "", "", "", texte(rang.totalHT()));
        }
        String anterieure = z(l.quantiteAnterieure()).signum() == 0 ? "" : texte(l.quantiteAnterieure());
        return List.of(code, designation(l), texte(l.unite()), texte(l.prixHT()), anterieure,
                texte(l.quantiteCumulee()), texte(l.quantite()), texte(l.totalHT()));
    }

    /** Désignation suivie du coefficient de la ligne en pourcentage quand il diffère de 1. */
    private static String designation(Ligne l) {
        BigDecimal coef = l.coefficient();
        if (coef == null || coef.compareTo(BigDecimal.ONE) == 0) {
            return texte(l.description());
        }
        return texte(l.description()) + " (" + pourcent(coef.movePointRight(2)) + ")";
    }

    /** Ligne d'approvisionnement ou de travaux supplémentaire telle qu'imprimée ; TVA en pourcentage. */
    private record Article(String numero, String code, String designation, String unite, BigDecimal quantite,
                           BigDecimal prixHT, BigDecimal tva, BigDecimal ht, BigDecimal ttc) {
    }

    /** Section omise sans ligne ; pied : Σ HT, Σ (TTC − HT), Σ TTC, puis {@code pied}. */
    private static void articles(Document doc, String titre, List<Article> articles, List<List<String>> pied) {
        if (articles.isEmpty()) {
            return;
        }
        section(doc, titre);
        List<List<String>> lignes = new ArrayList<>(articles.stream().map(a -> List.of(texte(a.numero()),
                texte(a.code()), texte(a.designation()), texte(a.unite()), texte(a.quantite()), texte(a.prixHT()),
                a.tva() == null ? "" : pourcent(a.tva()), texte(a.ht()))).toList());
        BigDecimal ht = articles.stream().map(a -> z(a.ht())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal ttc = articles.stream().map(a -> z(a.ttc())).reduce(BigDecimal.ZERO, BigDecimal::add);
        lignes.add(total(TOTAL_HT, ht));
        lignes.add(total("Total TVA", ttc.subtract(ht)));
        lignes.add(total("Total TTC", ttc));
        lignes.addAll(pied);
        ajouter(doc, chiffres(List.of(NUMERO, CODE, DESIGNATION, UNITE, "Quantité", PU_HT, TVA, "Montant HT"),
                lignes, 4));
    }

    private static List<String> total(String libelle, BigDecimal montant) {
        return List.of("", libelle, "", "", "", "", "", texte(montant));
    }

    private static void retenuesForfaitaires(Document doc, List<RetenueDecompteDto> retenues) {
        if (retenues.isEmpty()) {
            return;
        }
        section(doc, RETENUES_FORFAITAIRES);
        List<List<String>> lignes = new ArrayList<>();
        retenues.forEach(r -> lignes.add(List.of(String.valueOf(lignes.size() + 1), texte(r.libelle()),
                texte(r.montant()))));
        lignes.add(List.of("", "Total", texte(somme(retenues))));
        ajouter(doc, chiffres(List.of(NUMERO, "Libellé", "Montant"), lignes, 2));
    }

    /** Lignes du « Résultat du décompte » : montants lus dans la fiche et les cumuls, HT / TVA = TTC ventilé au taux du lot. */
    private static List<List<String>> resultat(ImpressionDecompte d) {
        DecompteDetailDto f = d.fiche();
        DecompteListItemDto t = f.decompte();
        CumulsDecompte c = d.cumuls();
        BigDecimal taux = d.tvaLot();
        BigDecimal tauxAppro = z(f.tauxApprovisionnement()).movePointLeft(2);
        BigDecimal avances = z(f.resteAvanceSurDecompte());
        BigDecimal aDeduire = z(f.avanceSurDecompte());
        return List.of(montant("Cumul Actuel", c.cumul()),
                montant("Cumul retenue de garantie", c.retenuesRemboursables()),
                montant("Total retenues remboursable", c.retenuesRemboursables()),
                ttc("Retenue d'assurance décennale" + taux(f.tauxAssuranceDEC()), d.retenues().dec(), taux),
                ttc("Retenue d'assurance tous risques chantier" + taux(f.tauxAssuranceTRC()), d.retenues().trc(), taux),
                ttc("Retenue de compte prorata" + taux(f.tauxCompteProrata()), d.retenues().prorata(), taux),
                montant("Total retenues non remboursable", c.retenuesNonRemboursables()),
                montant("Total retenues", c.totalRetenues()),
                montant("Cumul actuel après retenue", c.cumulApresRetenue()),
                montant("Cumul précédent après retenue", c.cumulPrecedentApresRetenue()),
                ttc("Travaux du mois", f.montantNetRetenueGarantie(), taux),
                ttc("Travaux supplémentaires", t.travauxSupplementaires(), taux),
                montant("Cumul travaux supplémentaires", c.cumulExtras()),
                ttc("Avenant", BigDecimal.ZERO, taux),
                ttc("Cumul avenant", BigDecimal.ZERO, taux),
                ttc("Ancienne valeur approvisionnement" + taux(f.tauxApprovisionnement()),
                        z(f.approvisionnementAncien()).multiply(tauxAppro), taux),
                ttc("Nouvelle valeur approvisionnement" + taux(f.tauxApprovisionnement()),
                        z(f.approvisionnementNouveau()).multiply(tauxAppro), taux),
                ttc("Remboursement approvisionnement", t.approvisionnementAPayer(), taux),
                List.of("Avances sur décompte", "", "", texte(avances)),
                List.of("Avance sur décompte à déduire", "", "", texte(aDeduire)),
                List.of("Reste des avances sur décompte", "", "", texte(avances.subtract(aDeduire))),
                ttc(RETENUES_FORFAITAIRES, somme(f.retenues()), taux),
                ttc("Remboursement compte prorata", f.remboursementCompteProrata(), taux),
                ttc("Amortissement d'avance" + taux(f.tauxAvance()), f.avanceAmortie(), taux),
                ttc("Montant à payer", t.netAPayer(), taux),
                List.of("Avancement des travaux", "", "", pourcent(c.avancement().movePointRight(2))));
    }

    private static List<String> ttc(String libelle, BigDecimal ttc, BigDecimal tvaLot) {
        return montant(libelle, Montant.deTtc(z(ttc), tvaLot));
    }

    private static List<String> montant(String libelle, Montant m) {
        return m == null ? List.of(libelle, "", "", "") : List.of(libelle, texte(m.ht()), texte(m.tva()), texte(m.ttc()));
    }

    /** « (x,xx %) » après un libellé ; taux déjà en pourcentage. */
    private static String taux(BigDecimal pourcentage) {
        return pourcentage == null ? "" : " (" + pourcent(pourcentage) + ")";
    }

    private static String pourcent(BigDecimal pourcentage) {
        return texte(pourcentage) + " %";
    }

    private static BigDecimal ratio(BigDecimal numerateur, BigDecimal base) {
        return z(base).signum() == 0 ? BigDecimal.ZERO : z(numerateur).divide(base, 12, RoundingMode.HALF_UP);
    }

    private static BigDecimal somme(List<RetenueDecompteDto> retenues) {
        return retenues.stream().map(r -> z(r.montant())).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Solde courant : Σ à payer − Σ payé, dans l'ordre des dates ; ligne Total. */
    private static List<List<String>> paiements(List<Paiement> paiements) {
        List<List<String>> lignes = new ArrayList<>();
        BigDecimal aPayer = BigDecimal.ZERO;
        BigDecimal paye = BigDecimal.ZERO;
        for (Paiement p : paiements) {
            aPayer = aPayer.add(z(p.aPayer()));
            paye = paye.add(z(p.paye()));
            lignes.add(List.of(texte(p.date()), texte(p.description()), texte(p.aPayer()), texte(p.paye()),
                    texte(aPayer.subtract(paye))));
        }
        lignes.add(List.of("", "Total", texte(aPayer), texte(paye), texte(aPayer.subtract(paye))));
        return lignes;
    }

    /** Chapitre du comparatif (modèle PrjWorkingOutWithoutDecompositionComparaison) ; « En moins » en valeur absolue. */
    private static void chapitre(Document doc, String libelle, List<Ligne> lignes, UnaryOperator<BigDecimal> quantiteMoins) {
        if (lignes.isEmpty()) {
            return;
        }
        section(doc, libelle);
        PdfPTable table = cadre(COMPARATIF_SOUS_ENTETES.size() + 3);
        table.setHeaderRows(2);
        for (String t : List.of(CODE, DESIGNATION, UNITE)) {
            PdfPCell c = entete(t);
            c.setRowspan(2);
            table.addCell(c);
        }
        for (String t : List.of("Quantité", "DIFFERENCES", "P.U.H.T", "DEPENSES", "SOMME DEPENSES")) {
            PdfPCell c = entete(t);
            c.setColspan(2);
            table.addCell(c);
        }
        COMPARATIF_SOUS_ENTETES.forEach(t -> table.addCell(entete(t)));
        List<List<String>> rangees = new ArrayList<>(lignes.stream().map(l -> comparaison(l, quantiteMoins)).toList());
        Ecarts t = lignes.stream().map(Ecarts::de).reduce(Ecarts.NUL, Ecarts::plus);
        List<String> sousTotal = new ArrayList<>(Collections.nCopies(9, ""));
        sousTotal.set(1, "Sous total chapitre " + libelle);
        sousTotal.addAll(List.of(texte(t.prevue()), texte(t.faite()), texte(t.enPlus()), texte(t.enMoins().abs())));
        rangees.add(sousTotal);
        remplir(table, rangees, 3);
        ajouter(doc, table);
    }

    private static List<String> comparaison(Ligne l, UnaryOperator<BigDecimal> quantiteMoins) {
        Ecarts e = Ecarts.de(l);
        BigDecimal ecartQuantite = z(l.quantiteCumulee()).subtract(z(l.quantitePrevue()));
        return List.of(texte(l.code()), texte(l.description()), texte(l.unite()), texte(l.quantitePrevue()),
                texte(l.quantiteCumulee()), texte(ecartQuantite.max(BigDecimal.ZERO)),
                texte(quantiteMoins.apply(ecartQuantite.min(BigDecimal.ZERO))), texte(l.prixPrevu()), texte(l.prixHT()),
                texte(e.prevue()), texte(e.faite()), texte(e.enPlus()), texte(e.enMoins().abs()));
    }

    /** Dépenses prévue (Qté prévue × PU prévu) et faite (PU exécuté × Qté exécutée), écart réparti en plus / en moins. */
    private record Ecarts(BigDecimal prevue, BigDecimal faite, BigDecimal enPlus, BigDecimal enMoins) {
        static final Ecarts NUL = new Ecarts(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        static Ecarts de(Ligne l) {
            BigDecimal prevue = z(l.quantitePrevue()).multiply(z(l.prixPrevu()));
            BigDecimal faite = z(l.prixHT()).multiply(z(l.quantiteCumulee()));
            BigDecimal ecart = faite.subtract(prevue);
            return new Ecarts(prevue, faite, ecart.max(BigDecimal.ZERO), ecart.min(BigDecimal.ZERO));
        }

        Ecarts plus(Ecarts o) {
            return new Ecarts(prevue.add(o.prevue), faite.add(o.faite), enPlus.add(o.enPlus), enMoins.add(o.enMoins));
        }
    }

    private static BigDecimal z(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
