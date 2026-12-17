package com.tsix.immocrm.services.achat.document;

import com.tsix.immocrm.domain.achat.MontantsPieceAchat.Totaux;
import com.tsix.immocrm.dto.achat.demandes.DatesDemandeAchat;
import com.tsix.immocrm.dto.achat.demandes.DemandeAchatFiche;
import com.tsix.immocrm.dto.achat.demandes.ElementDemandeAchat;
import com.tsix.immocrm.dto.achat.demandes.FournisseurDemandeAchat;
import com.tsix.immocrm.dto.achat.demandes.LigneOffreDemandeAchat;
import com.tsix.immocrm.dto.achat.demandes.OffreDemandeAchat;
import com.tsix.immocrm.entities.buy.BuySelectionLine;
import com.tsix.immocrm.services.achat.demandes.ImpressionDia;
import com.tsix.immocrm.web.export.MiseEnPagePdf;
import org.openpdf.text.Document;
import org.openpdf.text.PageSize;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.PdfPTable;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.champs;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.section;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.tableau;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.taux;
import static com.tsix.immocrm.services.achat.document.ReglementPdfRenderer.titre;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.NORMAL;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.SECTION;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.ajouter;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.paragraphe;
import static com.tsix.immocrm.web.export.MiseEnPagePdf.texte;

/** Rendus PDF des 4 états d'une DIA (FEATURE-imp5b-impression-dia.md). */
@Component
public class DiaPdfRenderer {

    private static final String VIDE = "—";
    private static final String FOURNISSEUR = "Fournisseur";
    private static final String CODE = "Code";
    private static final String PROJET = "Projet";
    private static final String TOTAL_HT = "Total HT";
    private static final String ESTIMATION = "ESTIMATION";
    private static final DateTimeFormatter JOUR_DATE = DateTimeFormatter.ofPattern("EEEE dd/MM/yyyy", Locale.FRENCH);
    private static final Comparator<OffreDemandeAchat> PAR_HT = Comparator
            .comparing(OffreDemandeAchat::totalHT, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(OffreDemandeAchat::code, Comparator.nullsFirst(Comparator.naturalOrder()));

    private final Clock horloge;

    public DiaPdfRenderer(Clock horlogeMetier) {
        this.horloge = horlogeMetier;
    }

    public byte[] fiche(ImpressionDia d) {
        DemandeAchatFiche f = d.fiche();
        DatesDemandeAchat dt = f.dates();
        Totaux e = d.estimation();
        return rendre(PageSize.A4, doc -> {
            titre(doc, "FICHE Demande interne d'achat : " + texte(f.code()));
            ajouter(doc, champs(CODE, texte(f.code()), "Date", texte(f.date()), "Description", v(f.description()),
                    "Module", el(f.module()), "Entité", el(f.societe()), PROJET, el(f.projet()), "Marché", el(f.lot()),
                    FOURNISSEUR, el(f.fournisseur()), "Procédure", el(f.procedure()),
                    "Statut", f.statut() == null ? VIDE : v(f.statut().libelle()), "Type", el(f.typeLot()),
                    "Catégorie", el(f.categorie()), "Déclencheur", el(f.declencheur()), "Devise", el(f.devise())));
            section(doc, "GENERAL");
            ajouter(doc, champs("Est. de base HT", v(f.prixEstimeHT()), "TVA", taux(f.tvaDefaut()),
                    "Est. de base TTC", v(f.prixEstimeTTC()), "Est. confidentielle HT", v(e.ht()),
                    "Est. confidentielle TTC", v(e.ttc()), "Paiement", el(f.paiement()),
                    "Sur (j)", v(f.delaiPaiement()), "Lancement", texte(dt.lancement()),
                    "Retrait dossier", texte(dt.retraitDossier()), "Échéance remise", texte(dt.echeanceOffres()),
                    "Report", texte(dt.report()), "Ouverture des plis", texte(dt.ouverturePlis()),
                    "Rapport de dépouillement", texte(dt.rapportDepouillement()),
                    "Adjudication", texte(dt.adjudication()), "Signature", texte(dt.signatureMarche())));
            section(doc, "PRESELECTION");
            ajouter(doc, tableau(List.of("Rejeté", FOURNISSEUR, "Envoi", "Retrait", "Dépôt", "Réf. B.O.", "Note"),
                    d.fournisseurs().stream().map(s -> List.of(texte(s.ecarte()), el(s.fournisseur()),
                            texte(s.lettreEnvoyee()), texte(s.retraitDossier()), texte(s.depot()),
                            v(s.referenceOdt()), v(s.notes()))).toList()));
            section(doc, "OFFRES");
            ajouter(doc, tableau(List.of("Sél.", "Date", CODE, FOURNISSEUR, "HT", "TTC"),
                    d.offres().stream().map(o -> List.of(texte(o.selectionnee()), texte(o.date()), v(o.code()),
                            el(o.fournisseur()), v(o.totalHT()), v(o.totalTTC()))).toList()));
            section(doc, "MODALITES DE PAIEMENT");
            ajouter(doc, tableau(List.of("Ordre", CODE, "%"), d.modalites().stream()
                    .map(m -> List.of(v(m.ordre()), v(m.code()), taux(m.ratio()))).toList()));
            section(doc, "BONS DE COMMANDE");
            ajouter(doc, tableau(List.of("Statut", "Date", CODE, FOURNISSEUR, "TTC"), d.bonsCommande().stream()
                    .map(b -> List.of(b.statut() == null ? VIDE : v(b.statut().libelle()), texte(b.date()),
                            v(b.code()), el(b.fournisseur()), v(b.montantTTC()))).toList()));
            section(doc, "AUTRES");
            ajouter(doc, champs("Notes", v(f.notes()), "Texte de lettre", v(f.texteLettre())));
        });
    }

    public byte[] comparaison(ImpressionDia d) {
        DemandeAchatFiche f = d.fiche();
        List<OffreDemandeAchat> offres = d.offres().stream().sorted(PAR_HT).toList();
        return rendre(PageSize.A4.rotate(), doc -> {
            titre(doc, "COMPARAISON");
            ajouter(doc, champs("Entité", el(f.societe()), PROJET, el(f.projet()),
                    "Demande interne d'achat", texte(f.code()) + " " + texte(f.description())));
            List<List<String>> lignes = new ArrayList<>(offres.stream()
                    .map(o -> List.of(el(o.fournisseur()), v(o.code()), v(o.totalHT()), v(o.totalTVA()),
                            v(o.totalTTC()))).toList());
            Totaux e = d.estimation();
            lignes.add(List.of(ESTIMATION, "", v(e.ht()), texte(e.tva()), v(e.ttc())));
            ajouter(doc, tableau(List.of(FOURNISSEUR, "Offre", "Montant HT", "TVA", "Montant TTC"), lignes));
            if (!d.lignes().isEmpty()) {
                section(doc, "Bordereau");
                ajouter(doc, croise(offres, d.lignes()));
            }
        });
    }

    public byte[] ouverturePlis(ImpressionDia d) {
        DemandeAchatFiche f = d.fiche();
        LocalDate ouverture = f.dates().ouverturePlis();
        return rendre(PageSize.A4.rotate(), doc -> {
            titre(doc, "TABLEAU D'OUVERTURE DES PLIS");
            ajouter(doc, paragraphe(ouverture == null ? "" : JOUR_DATE.format(ouverture), NORMAL));
            ajouter(doc, champs("PROJET", el(f.projet()),
                    "DEMANDE INTERNE D'ACHAT", texte(f.code()) + " " + texte(f.description()),
                    "Budget de base =", "", "Budget estimé =", texte(f.prixEstimeTTC())));
            List<String> cases = Collections.nCopies(8, "");
            ajouter(doc, tableau(List.of(FOURNISSEUR, "OFFRE", "CLASSIFICATION", "CNSS", "INSPECTION DE TRAVAIL",
                    "ATT. BANQUE", "ATT. ASSURANCE", "REFERENCE", "OBSERVATIONS"), d.fournisseurs().stream()
                    .map(s -> {
                        List<String> l = new ArrayList<>(List.of(el(s.fournisseur())));
                        l.addAll(cases);
                        return l;
                    }).toList()));
            ajouter(doc, paragraphe("Conclusion :", SECTION));
            ajouter(doc, paragraphe("DIRECTION TECHNIQUE", SECTION));
        });
    }

    public byte[] choixFournisseur(ImpressionDia d) {
        Optional<OffreDemandeAchat> retenue = d.offres().stream().filter(OffreDemandeAchat::selectionnee).findFirst();
        String dateOffre = retenue.map(o -> texte(o.date())).orElse("");
        String montant = retenue.map(OffreDemandeAchat::totalTTC)
                .map(m -> montantLettre().format(m)).orElse("");
        return rendre(PageSize.A4, doc -> {
            if (d.fournisseurs().isEmpty()) {
                ajouter(doc, paragraphe("Aucun fournisseur consulté.", NORMAL));
            }
            for (int i = 0; i < d.fournisseurs().size(); i++) {
                if (i > 0) {
                    doc.newPage();
                }
                lettre(doc, d.fournisseurs().get(i), dateOffre, montant);
            }
        });
    }

    public byte[] bordereauPrix(ImpressionDia d) {
        return squelette(PageSize.A4, "BORDEREAU DES PRIX", d);
    }

    public byte[] bordereauPrixVierge(ImpressionDia d) {
        return squelette(PageSize.A4, "BORDEREAU DES PRIX VIERGE", d);
    }

    public byte[] lettresConsultation(ImpressionDia d) {
        return squelette(PageSize.A4, "LETTRES DE CONSULTATION", d);
    }

    public byte[] comparaisonDifferences(ImpressionDia d) {
        return squelette(PageSize.A4.rotate(), "COMPARAISON DES DIFFERENCES", d);
    }

    public byte[] comparaisonPonderee(ImpressionDia d) {
        return squelette(PageSize.A4.rotate(), "COMPARAISON PONDERE", d);
    }

    private byte[] squelette(Rectangle page, String titre, ImpressionDia d) {
        return rendre(page, doc -> titre(doc, titre + " " + texte(d.fiche().code())));
    }

    /** Texte du modèle BuySelectionSupplierChoice repris tel quel (décision 4) ; champs spécifiques absents → « — ». */
    private void lettre(Document doc, FournisseurDemandeAchat s, String dateOffre, String montant) {
        ajouter(doc, paragraphe("La Présidente Directrice Générale de la Société", SECTION));
        ajouter(doc, paragraphe("Du Pôle de Compétitivité Monastir-El Fejja", SECTION));
        ajouter(doc, paragraphe("à", NORMAL));
        ajouter(doc, paragraphe("Monsieur le Gérant de l'entreprise " + el(s.fournisseur()).toUpperCase(Locale.FRENCH),
                SECTION));
        ajouter(doc, paragraphe("Tunis Le " + texte(s.lettreEnvoyee()), NORMAL));
        ajouter(doc, paragraphe(String.format("Ref : REF/DG/DM/XXX/%02d", LocalDate.now(horloge).getYear() % 100),
                NORMAL));
        ajouter(doc, paragraphe("Projet : " + VIDE, NORMAL));
        ajouter(doc, paragraphe("Objet : " + VIDE, NORMAL));
        ajouter(doc, paragraphe("Votre offre du " + dateOffre, NORMAL));
        ajouter(doc, paragraphe("Monsieur;", NORMAL));
        ajouter(doc, paragraphe("Suite à votre participation à la consultation citée en objet, j'ai l'honneur de vous"
                + " informer que votre offre d'un montant de " + montant + " dt TTC a été retenue.", NORMAL));
        ajouter(doc, paragraphe("A ce titre je vous prie de prendre l'attache des services de mfcpole pour finaliser"
                + " les démarches d'usage.", NORMAL));
        ajouter(doc, paragraphe("Veuillez agréer Monsieur, mes salutations distinguées", NORMAL));
    }

    /** Lignes du bordereau × fournisseurs : PU HT net de la ligne d'offre de même code, Total HT = PU × quantité de la DIA. */
    private static PdfPTable croise(List<OffreDemandeAchat> offres, List<BuySelectionLine> lignes) {
        List<String> entetes = new ArrayList<>(List.of(CODE, "Description", "Unité", "Quantité"));
        offres.forEach(o -> entetes.addAll(List.of(el(o.fournisseur()) + " PU HT", TOTAL_HT)));
        entetes.addAll(List.of(ESTIMATION + " PU HT", TOTAL_HT));
        List<Map<String, BigDecimal>> prix = offres.stream().map(o -> o.lignes().stream()
                .filter(l -> l.code() != null && l.prixApresRemiseHT() != null)
                .collect(Collectors.toMap(LigneOffreDemandeAchat::code, LigneOffreDemandeAchat::prixApresRemiseHT,
                        (a, b) -> a))).toList();
        return tableau(entetes, lignes.stream().map(l -> {
            List<String> r = new ArrayList<>(List.of(v(l.getCode()), v(l.getDescription()), v(l.getUnity()),
                    v(l.getQuantity())));
            prix.forEach(p -> r.addAll(prixEtTotal(p.get(l.getCode()), l.getQuantity())));
            r.addAll(prixEtTotal(l.getUnitPriceHT(), l.getQuantity()));
            return r;
        }).toList());
    }

    // voir FEATURE-imp5b-impression-dia.md « COMPARAISON » : le modèle OMRAN multiplie par la quantité de la DIA.
    private static List<String> prixEtTotal(BigDecimal pu, BigDecimal quantite) {
        BigDecimal total = pu == null || quantite == null ? null : pu.multiply(quantite);
        return List.of(v(pu), v(total));
    }

    /** Modèle OMRAN « ### ### ##0.000 » : milliers séparés par une espace. */
    private static DecimalFormat montantLettre() {
        DecimalFormatSymbols s = DecimalFormatSymbols.getInstance(Locale.FRANCE);
        s.setGroupingSeparator(' ');
        return new DecimalFormat("#,##0.000", s);
    }

    private byte[] rendre(Rectangle page, Consumer<Document> corps) {
        return MiseEnPagePdf.rendre(page, MiseEnPagePdf.editeLe(horloge), corps);
    }

    private static String el(ElementDemandeAchat e) {
        if (e == null) {
            return VIDE;
        }
        return v(e.libelle() == null ? e.code() : e.libelle());
    }

    /** Valeur imprimée ; vide → « — » (les dates passent par {@code texte} : vides en blanc). */
    private static String v(Object valeur) {
        String t = texte(valeur);
        return t.isBlank() ? VIDE : t;
    }
}
