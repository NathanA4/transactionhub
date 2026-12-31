export function Placeholder({ title, note }: { title: string; note: string }) {
  return (
    <>
      <h1 className="text-xl font-semibold tracking-tight">{title}</h1>
      <p className="mt-2 text-sm text-muted">{note}</p>
    </>
  );
}
