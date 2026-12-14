type LogoMarkProps = {
  size?: number;
  className?: string;
};

/**
 * Two equal bars, offset: a balanced pair of postings moving between accounts.
 * The rounded square takes the current text color, so the mark follows the theme.
 */
export function LogoMark({ size = 24, className }: LogoMarkProps) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      aria-hidden="true"
      className={className}
    >
      <rect width="24" height="24" rx="6" fill="currentColor" />
      <rect x="5" y="8" width="10" height="2.75" rx="1.375" fill="var(--background)" />
      <rect x="9" y="13.25" width="10" height="2.75" rx="1.375" fill="var(--accent)" />
    </svg>
  );
}

export function Logo({ className }: { className?: string }) {
  return (
    <span className={`inline-flex items-center gap-2 ${className ?? ""}`}>
      <LogoMark size={22} />
      <span className="text-[15px] font-semibold tracking-tight">TransactionHub</span>
    </span>
  );
}
