# ImpressionsAchatController

## lister

États OMRAN (`AdmReportData`) imprimables pour la nature de la pièce, chacun gardé par le droit `toolPrint` de la **liste** de sa nature : facture → `fiche`, `virement` (`Yes.Stl.Front.Debit.InvoiceList.toolPrint`) ; avoir → `fiche` (`Yes.Stl.Front.Debit.RefundList.toolPrint`) ; pièce à payer → `fiche` (`Yes.Stl.Front.Debit.DocumentToPayList.toolPrint`) ; bon de commande → `fiche`, `fiche-lignes-groupees`, `suivi` (`Yes.Buy.Front.Order.OrderList.toolPrint`). L'Administrateur a tous les droits. Droit absent ou autre nature (devis, livraison…) → liste vide, jamais 403. Voir `instructions/FEATURE-imp1-impression-factures.md` et `FEATURE-imp4a-impression-commandes.md`.

## imprimer

Ordre des refus : 404 pièce invisible ou inconnue → 404 code non proposé pour la nature (ex. `virement` sur un avoir, code inconnu) → 403 droit d'impression de la nature absent. Nom du fichier : `<code>-<code de la pièce>.pdf`, `/` remplacé par `-`. `virement` rend le même document que `paiement-approuve.pdf` ; `fiche` reproduit la fiche OMRAN de la nature (en-tête, lignes, TVA, totaux et retenues, règlements, reste à régler, pied « Edité le … / Page n / m »), montants relus en base sans recalcul. Bon de commande : `fiche` sans retenues, règlements ni reste à régler ; `fiche-lignes-groupees` = code, description, forfait HT et total HT par ligne, puis les notes 2 ; `suivi` = quantités commandées, livrées et restant à livrer par ligne, cumulées puis par bon de livraison, sans montant.
