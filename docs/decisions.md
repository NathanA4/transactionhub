# Design Decisions

**Money is stored as whole numbers.** $10.50 is saved as 1050 cents. Computers can make tiny rounding errors with decimals and whole numbers avoid that. Every amount also carries its currency so dollars and birr can never be added together by mistake.

**Sign-in uses random tokens.** Signing in gives you a random token that works for 12 hours. The database keeps only a scrambled version of it so a leaked database doesn't give anyone a working token. Signing out cancels the token right away.

**Money moves through a double-entry ledger.** Every move of money is written down twice, once taken out of one account and once put into another, so the two sides always add up to zero. Each merchant gets a pending and an available account per currency and the platform has its own clearing and fees accounts. If the numbers ever don't balance something is wrong and its easy to spot.

**Refunds don't return the fee.** The customer gets their money back but the platform keeps what it charged for the payment. That means refunding everything can leave a merchant a little below zero until their next payment. Only owners and admins can refund.
