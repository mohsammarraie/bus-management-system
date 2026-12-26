import type { Assignment, ScheduledStop } from '../scheduling/scheduling.models';

export type TripStatus = 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED';
export type TripAction = 'start' | 'complete' | 'cancel';

export interface Driver {
  id: number;
  username: string;
}

export interface DriverAssignment {
  assignment: Assignment;
  earliestStart: string;
  stopTimes: ScheduledStop[];
}

export interface Trip {
  id: number;
  assignmentId: number;
  routeCode: string;
  registrationNumber: string;
  serviceDate: string;
  plannedStart: string;
  plannedEnd: string;
  status: TripStatus;
  startedAt: string;
  endedAt: string | null;
}

export function withinStartWindow(booking: DriverAssignment, now: number): boolean {
  return Date.parse(booking.earliestStart) <= now && now < Date.parse(booking.assignment.endsAt);
}
