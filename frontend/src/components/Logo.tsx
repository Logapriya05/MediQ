export default function Logo({ className = 'h-12 w-auto' }: { className?: string }) {
  return <img src='/logo.png' alt='MediQ: Care Today. Healthier Tomorrow.' className={className} />
}
