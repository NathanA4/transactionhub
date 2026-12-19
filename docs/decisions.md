# Design Decisions

**Money is stored as whole numbers.** $10.50 is saved as 1050 cents. Computers can make tiny rounding errors with decimals and whole numbers avoid that. Every amount also carries its currency so dollars and birr can never be added together by mistake.

**Sign-in uses random tokens.** Signing in gives you a random token that works for 12 hours. The database keeps only a scrambled version of it so a leaked database doesn't give anyone a working token. Signing out cancels the token right away.
