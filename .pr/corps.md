## Quoi

Dans le Bilan projet, la colonne « Coût prévisionnel » reprend maintenant la formule `CostTotal` d'OMRAN (`PrjMarketMonitoringView`).

- Lot terminé : total des factures, y compris le stock et les fluctuations facturés.
- Sinon, marché nul : l'estimation.
- Sinon : marché ajusté + dépassements + travaux supplémentaires + fluctuations décomptées.

Les avenants n'entrent dans aucun des trois cas. La liste et la fiche des lots gardent leur propre coût prévisionnel, qui suit une autre formule d'OMRAN.

Spec : `FEATURE-bilan-cout-total.md`. Ce changement touche à l'argent (règle 6) : un seul calcul, `CalculLot.coutTotalBilan()`, et deux revues.

## Preuves

- 4 tests d'acceptation verrouillés : 3 étaient rouges avec l'ancienne valeur et passent maintenant ; le 4e vérifie que la liste des lots n'a pas changé.
- `gate.mjs back` : 160 tests, 0 échec, DUPLI 0 %.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
