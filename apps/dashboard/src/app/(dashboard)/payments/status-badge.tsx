const STATUSES = {
  REQUIRES_CONFIRMATION: ["Not confirmed", "text-muted"],
  PROCESSING: ["Processing", "text-info"],
  REQUIRES_CAPTURE: ["Ready to capture", "text-warning"],
  SUCCEEDED: ["Succeeded", "text-success"],
  DECLINED: ["Declined", "text-danger"],
  CANCELED: ["Canceled", "text-muted"],
  EXPIRED: ["Expired", "text-muted"],
};

export type PaymentStatus = keyof typeof STATUSES;

export function StatusBadge({ status }: { status: PaymentStatus }) {
  const [label, color] = STATUSES[status];
  return <span className={`rounded-full bg-surface-muted px-2 py-0.5 text-xs font-medium ${color}`}>{label}</span>;
}
