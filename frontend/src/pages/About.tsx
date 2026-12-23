import { assets } from '../assets'
import PageTitle from '../components/PageTitle'

export default function About() {
  const cards = [
    ['EFFICIENCY:', 'Live availability from each doctor\'s own schedule, so you only see slots that can really be booked.'],
    ['CONVENIENCE:', 'Book, pay, reschedule or cancel online from one place.'],
    ['RELIABILITY:', 'A slot can never be given to two patients, and payments are confirmed only by the payment provider.'],
  ]
  return (
    <div>
      <PageTitle title='About us' className='text-center text-2xl pt-10 text-[#707070]'>ABOUT <span className='text-gray-700 font-semibold'>US</span></PageTitle>
      <div className='my-10 flex flex-col md:flex-row gap-12'>
        <img className='w-full md:max-w-[360px]' src={assets.about_image} alt='' />
        <div className='flex flex-col justify-center gap-6 md:w-2/4 text-sm text-gray-600'>
          <p>Welcome to MediQ, your partner for booking doctor appointments quickly and reliably. We know how frustrating it is to call clinics, wait on hold and still end up with a clash.</p>
          <p>MediQ shows each approved doctor's real availability, holds your slot while you pay, and confirms it the moment the payment provider verifies your payment.</p>
          <h2 className='font-bold text-gray-800'>Our Vision</h2>
          <p>A simple, trustworthy booking experience for every patient, and an easy schedule for every doctor.</p>
        </div>
      </div>
      <h2 className='text-xl my-4'>WHY <span className='text-gray-700 font-semibold'>CHOOSE US</span></h2>
      <div className='flex flex-col md:flex-row mb-20'>
        {cards.map(([t, d]) => (
          <div key={t} className='border px-10 md:px-16 py-8 sm:py-16 flex flex-col gap-5 text-[15px] hover:bg-primary hover:text-white transition-all duration-300 text-gray-600'>
            <h3 className='font-bold'>{t}</h3><p>{d}</p>
          </div>
        ))}
      </div>
    </div>
  )
}
