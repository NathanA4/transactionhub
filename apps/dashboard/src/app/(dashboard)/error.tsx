"use client";

export default function DashboardError() {
  return (
    <div role="alert">
      <h1 className="text-xl font-semibold tracking-tight">This page didn&apos;t load</h1>
      <p className="mt-2 text-sm text-muted">Something went wrong on our side.</p>
      <button onClick={() => window.location.reload()} className="mt-4 text-sm text-accent hover:underline">
        Try again
      </button>
    </div>
  );
}
