
export default function Footer() {
  return (
    <footer className='md:mx-10'>
      <div className='flex flex-col sm:grid grid-cols-[3fr_1fr_1fr] gap-14 my-10 mt-40 text-sm'>
        <div>
          <img src='/logo-full.png' alt='MediQ: Care Today. Healthier Tomorrow.' className='mb-5 w-64' />
          <p className='w-full md:w-2/3 text-gray-600 leading-6'>
            MediQ is an online doctor appointment platform that connects patients with approved doctors.
            Browse doctors by specialty, see real-time availability, book a slot that is guaranteed not to be
            double-booked, and pay securely. Doctors manage their weekly schedule and leave from their own dashboard.
          </p>
        </div>
        <div>
          <h2 className='text-xl font-medium mb-5'>COMPANY</h2>
          <ul className='flex flex-col gap-2 text-gray-600'>
            <li><a href='/'>Home</a></li>
            <li><a href='/about'>About us</a></li>
            <li><a href='/doctor/register'>Join as a doctor</a></li>
            <li><a href='/contact'>Contact</a></li>
          </ul>
        </div>
        <div>
          <h2 className='text-xl font-medium mb-5'>GET IN TOUCH</h2>
          <ul className='flex flex-col gap-2 text-gray-600'>
            <li>+91 00000 00000</li>
            <li>support@mediq.example</li>
          </ul>
        </div>
      </div>
      <hr />
      <p className='py-5 text-sm text-center'>Copyright {new Date().getFullYear()} © MediQ. Demo project with synthetic data.</p>
    </footer>
  )
}
