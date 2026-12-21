export default function Logo({ className = 'w-40' }: { className?: string }) {
  return <img src='/logo.svg' alt='MediQ' className={className} />
}
